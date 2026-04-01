package com.example.account.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Audit log payload published to the shared SQS logging queue.
 * Consumed by the centralised Logging Lambda which writes to DynamoDB Logs.
 *
 * Schema is intentionally aligned with the client-service LogMessage so both
 * services share one Lambda consumer. clientId is String (UUID) here vs Long
 * in client-service; the Lambda normalises it to String before writing to DynamoDB.
 */
public record LogMessage(
        String id,
        String crudType,
        List<Change> changes,
        String agentId,
        String adminId,
        String clientId,
        String eventTimestamp
) {
    public static LogMessage of(String crudType, String clientId, String agentId) {
        return new LogMessage(
                UUID.randomUUID().toString(),
                crudType,
                List.of(),
                agentId,
                null,
                clientId,
                Instant.now().toString()
        );
    }

    public record Change(String field, String before, String after) {}
}
