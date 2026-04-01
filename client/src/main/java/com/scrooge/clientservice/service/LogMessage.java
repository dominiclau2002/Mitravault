package com.scrooge.clientservice.service;

import com.scrooge.clientservice.entity.LogCrudType;
import java.time.Instant;
import java.util.List;

/**
 * Payload sent to SQS for logging. The Lambda logging service consumes
 * these messages and writes them to DynamoDB.
 */
public record LogMessage(
        String id,
        String crudType,
        List<Change> changes,
        String agentId,
        String adminId,
        Long clientId,
        String eventTimestamp
) {
    public static LogMessage of(LogCrudType type, List<Change> changes,
                                String agentId, String adminId, Long clientId) {
        Instant now = Instant.now();
        return new LogMessage(
                java.util.UUID.randomUUID().toString(),
                type.name(),
                changes,
                agentId,
                adminId,
                clientId,
                now.toString()
        );
    }

    public record Change(
            LogField field,
            String before,
            String after
    ) {
    }
}
