package com.scrooge.clientservice.service;

import com.scrooge.clientservice.entity.LogCrudType;
import java.time.Instant;

/**
 * Payload sent to SQS for logging. The Lambda logging service consumes
 * these messages and writes them to DynamoDB.
 */
public record LogMessage(
        String id,
        String crudType,
        String attributeName,
        String beforeValue,
        String afterValue,
        String agentId,
        Long clientId,
        String eventTimestamp
) {
    public static LogMessage of(LogCrudType type, String attribute, String beforeValue, String afterValue,
                                String agentId, Long clientId) {
        Instant now = Instant.now();
        return new LogMessage(
                java.util.UUID.randomUUID().toString(),
                type.name(),
                attribute,
                beforeValue,
                afterValue,
                agentId,
                clientId,
                now.toString()
        );
    }
}
