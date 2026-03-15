package com.scrooge.clientservice.service;

import com.scrooge.clientservice.entity.ClientAgentAssignmentHistoryEntity;
import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.entity.LogCrudType;
import com.scrooge.clientservice.repository.ClientAgentAssignmentHistoryRepository;
import com.scrooge.clientservice.repository.ClientRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies disabled-agent client reassignment to target agents.
 *
 * Distribution uses a least-loaded strategy based on current ownership counts with
 * deterministic tie-breaking, and records assignment history plus logs per moved client.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ClientReassignmentService {
    private static final String DEFAULT_REASON = "agent_disabled";
    private static final String DEFAULT_CHANGED_BY = "user-service";

    private final ClientRepository clientRepository;
    private final ClientAgentAssignmentHistoryRepository assignmentHistoryRepository;
    private final LogService logService;
    private final ClientReadCache clientReadCache;

    /**
     * Main reassignment method
     *
     * The method validates the event, computes target load, redistributes ownership using
     * least-loaded selection with deterministic tie-breakers, updates assignment history,
     * emits ownership-change logs, and persists client owner changes in one transaction.
     *
     * @param event disabled-agent reassignment request from inbox processing
     * @return number of clients successfully reassigned
     */
    @Transactional
    public int reassign(AgentDisabledReassignmentEvent event) {
        // Validate required fields and invariants before any DB work.
        validate(event);
        String eventId = event.eventId().trim();

        // Normalize and default optional fields so downstream behavior is deterministic.
        List<String> targets = sanitizedTargets(event);
        String disabledAgentId = event.disabledAgentId().trim();
        String reason = isBlank(event.changeReason()) ? DEFAULT_REASON : event.changeReason().trim();
        String changedBy = isBlank(event.changedBy()) ? DEFAULT_CHANGED_BY : event.changedBy().trim();

        // Process clients in stable order to keep reassignment deterministic and testable.
        List<ClientEntity> clients = new ArrayList<>(clientRepository.findByAgentId(disabledAgentId));
        clients.sort(Comparator.comparing(ClientEntity::getClientId));

        // Snapshot current target load once, then keep an in-memory running tally for this batch.
        Map<String, Long> loadByAgent = new HashMap<>();
        Map<String, Integer> assignedInBatch = new HashMap<>();
        for (String target : targets) {
            loadByAgent.put(target, clientRepository.countByAgentId(target));
            assignedInBatch.put(target, 0);
        }

        Instant now = Instant.now();
        int reassignedCount = 0;
        for (ClientEntity client : clients) {
            // Pick the least loaded agent for this client
            String targetAgent = pickLeastLoaded(loadByAgent, assignedInBatch);
            String fromAgent = client.getAgentId();

            // Update in-memory owner; saveAll() persists all changes at the end.
            client.setAgentId(targetAgent);

            // Invalidate old owner cache entry to prevent stale ownership reads.
            clientReadCache.evictOwnedClient(fromAgent, client.getClientId());

            // Maintain assignment timeline: close previous open row, insert new open row.
            assignmentHistoryRepository.closeOpenAssignment(client.getClientId(), now);
            assignmentHistoryRepository.save(newAssignment(client.getClientId(), targetAgent, now, reason, changedBy, eventId));

            // Emit per-client ownership change log.
            logService.log(
                    LogCrudType.UPDATE,
                    List.of(new LogMessage.Change(LogField.AGENT_ID, fromAgent, targetAgent)),
                    changedBy,
                    client.getClientId());
            
            //TODO: send a message to email service's SQS to trigger notification email to the new agent about this reassignment

            // Update running load counters so subsequent picks reflect this reassignment.
            loadByAgent.put(targetAgent, loadByAgent.get(targetAgent) + 1L);
            assignedInBatch.put(targetAgent, assignedInBatch.get(targetAgent) + 1);
            reassignedCount++;
        }

        // Persist all client owner changes in a single batch for efficiency.
        clientRepository.saveAll(clients);

        log.info("Processed reassignment event: eventId={} disabledAgentId={} reassignedCount={} targets={}",
                eventId, disabledAgentId, reassignedCount, targets.size());
        return reassignedCount;
    }

    /**
     * Validates the payload to make sure it follows this requirement
     * - eventId, disabledAgentId are required and not blank
     * - replacementAgentIds must contain at least one non-blank value, and must not include the disabledAgentId
     */
    private static void validate(AgentDisabledReassignmentEvent event) {
        if (event == null) {
            throw new IllegalArgumentException("event is required");
        }
        if (isBlank(event.eventId())) {
            throw new IllegalArgumentException("eventId is required");
        }
        if (isBlank(event.disabledAgentId())) {
            throw new IllegalArgumentException("disabledAgentId is required");
        }
        List<String> targets = event.replacementAgentIds();
        if (targets == null || targets.isEmpty()) {
            throw new IllegalArgumentException("replacementAgentIds must not be empty");
        }
        String disabled = event.disabledAgentId().trim();
        List<String> sanitized = targets.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .toList();
        if (sanitized.isEmpty()) {
            throw new IllegalArgumentException("replacementAgentIds must contain at least one non-blank value");
        }
        boolean containsDisabled = sanitized.stream().anyMatch(disabled::equals);
        if (containsDisabled) {
            throw new IllegalArgumentException("replacementAgentIds must not include disabledAgentId");
        }
    }

    // Trim, filter out blank, sort, and deduplicate targets for consistent processing and logging
    private static List<String> sanitizedTargets(AgentDisabledReassignmentEvent event) {
        List<String> result = new ArrayList<>();
        for (String target : event.replacementAgentIds()) {
            if (target == null) {
                continue;
            }
            String trimmed = target.trim();
            if (!trimmed.isBlank()) {
                result.add(trimmed);
            }
        }
        result.sort(String::compareTo);
        return result.stream().distinct().toList();
    }

    /**
     * Chooses the least loaded agent based on:
     * 1) current ownership count from the database
     * 2) number of clients already assigned in this batch (to avoid overloading a single agent when processing a large batch)
     * 3) smallest agent ID as deterministic tie-breaker for consistent assignment and testing
     */
    private static String pickLeastLoaded(Map<String, Long> loadByAgent, Map<String, Integer> assignedInBatch) {
        return loadByAgent.entrySet().stream()
                .min(Comparator.<Map.Entry<String, Long>>comparingLong(Map.Entry::getValue)
                        .thenComparing(entry -> assignedInBatch.getOrDefault(entry.getKey(), 0))
                        .thenComparing(Map.Entry::getKey))
                .map(Map.Entry::getKey)
                .orElseThrow(() -> new IllegalStateException("No target agents available"));
    }

    /**
     * Creates a new client-agent assignment history entry.
     */
    private static ClientAgentAssignmentHistoryEntity newAssignment(
            Long clientId,
            String toAgentId,
            Instant now,
            String reason,
            String changedBy,
            String sourceEventId) {
        ClientAgentAssignmentHistoryEntity row = new ClientAgentAssignmentHistoryEntity();
        row.setClientId(clientId);
        row.setAgentId(toAgentId);
        row.setStartAt(now);
        row.setEndAt(null);
        row.setChangeReason(reason);
        row.setChangedBy(changedBy);
        row.setNote(null);
        row.setSourceEventId(sourceEventId);
        return row;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
