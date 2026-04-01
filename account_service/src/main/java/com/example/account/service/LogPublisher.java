package com.example.account.service;

import com.example.account.config.LogProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

/**
 * Fire-and-forget SQS publisher for account audit log events.
 *
 * Unlike the client-service outbox pattern (which uses Aurora for durability),
 * account-service uses DynamoDB and has no relational transaction to piggyback on.
 * Publishes directly to SQS after the DynamoDB write succeeds. A failed publish
 * means a missed audit entry — acceptable given the best-effort logging queue design.
 *
 * No-ops when LOG_SQS_QUEUE_URL is not configured (SqsClient bean absent).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LogPublisher {

    private final ObjectProvider<SqsClient> sqsClientProvider;
    private final LogProperties logProperties;

    public void publish(LogMessage message) {
        String queueUrl = logProperties.getSqs().getQueueUrl();
        if (queueUrl == null || queueUrl.isBlank()) {
            return;
        }
        SqsClient sqsClient = sqsClientProvider.getIfAvailable();
        if (sqsClient == null) {
            return;
        }
        try {
            String body = toJson(message);
            sqsClient.sendMessage(SendMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .messageBody(body)
                    .build());
            log.debug("Published audit log: crudType={} clientId={}", message.crudType(), message.clientId());
        } catch (Exception e) {
            log.warn("Failed to publish audit log for clientId={} crudType={}: {}",
                    message.clientId(), message.crudType(), e.getMessage());
        }
    }

    /**
     * Serialises a LogMessage to JSON without requiring Jackson on the classpath.
     * LogMessage has no nested changes for CREATE/DELETE so the changes array is always empty.
     */
    private static String toJson(LogMessage message) {
        return "{" +
               "\"id\":" + jsonString(message.id()) + "," +
               "\"crudType\":" + jsonString(message.crudType()) + "," +
               "\"changes\":[]," +
               "\"agentId\":" + jsonString(message.agentId()) + "," +
               "\"adminId\":" + jsonString(message.adminId()) + "," +
               "\"clientId\":" + jsonString(message.clientId()) + "," +
               "\"eventTimestamp\":" + jsonString(message.eventTimestamp()) +
               "}";
    }

    private static String jsonString(String value) {
        if (value == null) {
            return "null";
        }
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
