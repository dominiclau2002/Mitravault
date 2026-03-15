package com.scrooge.clientservice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.clientservice.config.ReassignmentProperties;
import com.scrooge.clientservice.entity.ClientReassignmentInboxEntity;
import com.scrooge.clientservice.entity.ReassignmentInboxStatus;
import com.scrooge.clientservice.repository.ClientReassignmentInboxRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Processes persisted reassignment inbox rows and executes business reassignment logic.
 *
 * Handles retry scheduling with backoff+jitter, dead-letter marking, and periodic cleanup
 * of processed rows past retention.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReassignmentInboxProcessor {
    private final ClientReassignmentInboxRepository inboxRepository;
    private final ClientReassignmentService reassignmentService;
    private final ReassignmentProperties properties;
    private final ObjectMapper objectMapper;

    @Scheduled(fixedDelayString = "${client-service.reassignment.inbox.processor-interval-ms:1000}")
    @Transactional
    public void processDueInboxRows() {
        int limit = Math.max(1, properties.getProcessorBatchSize());
        List<ClientReassignmentInboxEntity> batch = inboxRepository.findNextDueBatch(limit);
        for (ClientReassignmentInboxEntity row : batch) {
            processOne(row);
        }
    }

    @Scheduled(fixedDelayString = "${client-service.reassignment.inbox.cleanup-interval-ms:86400000}")
    @Transactional
    public void cleanupProcessedRows() {
        int retentionDays = Math.max(1, properties.getProcessedRetentionDays());
        Instant cutoff = Instant.now().minus(Duration.ofDays(retentionDays));
        int deleted = inboxRepository.deleteProcessedOlderThan(cutoff);
        if (deleted > 0) {
            log.info("Cleaned {} processed reassignment inbox rows older than {} days", deleted, retentionDays);
        }
    }

    private void processOne(ClientReassignmentInboxEntity row) {
        try {
            AgentDisabledReassignmentEvent event = objectMapper.readValue(row.getMessageBody(), AgentDisabledReassignmentEvent.class);
            int reassigned = reassignmentService.reassign(event);
            row.setStatus(ReassignmentInboxStatus.PROCESSED);
            row.setProcessedAt(Instant.now());
            row.setReassignedCount(reassigned);
            row.setLastError(null);
            row.setNextAttemptAt(Instant.now());
            inboxRepository.save(row);
        } catch (Exception e) {
            markFailed(row, e.getMessage());
        }
    }

    private void markFailed(ClientReassignmentInboxEntity row, String errorMessage) {
        int nextRetry = row.getRetryCount() + 1;
        row.setRetryCount(nextRetry);
        row.setLastError(errorMessage == null ? "Unknown reassignment error" : errorMessage);
        int maxRetries = Math.max(1, properties.getMaxRetries());
        if (nextRetry >= maxRetries) {
            row.setStatus(ReassignmentInboxStatus.DEAD_LETTER);
            row.setProcessedAt(Instant.now());
            row.setNextAttemptAt(Instant.now());
            inboxRepository.save(row);
            log.error("Reassignment inbox event={} reached max retries ({}), marked DEAD_LETTER",
                    row.getEventId(), nextRetry);
            return;
        }
        row.setStatus(ReassignmentInboxStatus.FAILED);
        long delayMs = computeBackoffDelayMillis(nextRetry);
        row.setNextAttemptAt(Instant.now().plus(Duration.ofMillis(delayMs)));
        inboxRepository.save(row);
        log.warn("Reassignment inbox event={} failed retry={} nextAttemptInMs={}: {}",
                row.getEventId(), nextRetry, delayMs, row.getLastError());
    }

    private long computeBackoffDelayMillis(int retryCount) {
        long baseMs = Math.max(1L, properties.getBackoffBaseMs());
        long maxMs = Math.max(baseMs, properties.getBackoffMaxMs());
        long exp;
        if (retryCount <= 1) {
            exp = baseMs;
        } else {
            int shift = Math.min(retryCount - 1, 30);
            exp = baseMs * (1L << shift);
        }
        long capped = Math.min(exp, maxMs);
        double ratio = properties.getBackoffJitterRatio();
        if (ratio <= 0d) {
            return capped;
        }
        double bounded = Math.min(ratio, 1d);
        long jitter = (long) (capped * bounded);
        long min = Math.max(0L, capped - jitter);
        long max = capped + jitter;
        return ThreadLocalRandom.current().nextLong(min, max + 1);
    }
}
