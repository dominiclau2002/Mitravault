package com.scrooge.clientservice.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.clientservice.entity.LogCrudType;
import com.scrooge.clientservice.entity.LogOutboxEntity;
import com.scrooge.clientservice.repository.LogOutboxRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes Logs events to the log outbox table.
 * A background publisher drains the outbox to SQS.
 * Uses its own writable transaction so READ endpoints can also emit audit logs
 * even when called from read-only contexts.
 */
@Service
@RequiredArgsConstructor
public class LogService {
    private final LogOutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;

    /** Persists an Logs event to the outbox in a dedicated writable transaction. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void log(LogCrudType type, List<LogMessage.Change> changes,
                    String agentId, String adminId, Long clientId) {
        LogMessage message = LogMessage.of(type, changes, agentId, adminId, clientId);
        try {
            String payload = objectMapper.writeValueAsString(message);
            outboxRepository.save(new LogOutboxEntity(payload));
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to serialize log message", e);
        }
    }
}
