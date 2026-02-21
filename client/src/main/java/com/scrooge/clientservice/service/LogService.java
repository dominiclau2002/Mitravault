package com.scrooge.clientservice.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.clientservice.entity.LogCrudType;
import com.scrooge.clientservice.entity.LogOutboxEntity;
import com.scrooge.clientservice.repository.LogOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Writes audit events to the log outbox table in the same transaction as
 * business operations. A background publisher drains the outbox to SQS.
 * Ensures every action is logged for compliance, even when SQS is temporarily unavailable.
 */
@Service
@RequiredArgsConstructor
public class LogService {
    private final LogOutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;

    /**
     * Persists an audit event to the outbox. Runs in the caller's transaction;
     * commits or rolls back with the business operation.
     */
    public void log(LogCrudType type, String attribute, String beforeValue, String afterValue,
                    String agentId, Long clientId) {
        LogMessage message = LogMessage.of(type, attribute, beforeValue, afterValue, agentId, clientId);
        try {
            String payload = objectMapper.writeValueAsString(message);
            outboxRepository.save(new LogOutboxEntity(payload));
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to serialize log message", e);
        }
    }
}
