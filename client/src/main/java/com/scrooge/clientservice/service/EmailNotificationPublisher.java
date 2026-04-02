package com.scrooge.clientservice.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.clientservice.config.EmailProperties;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

/**
 * Publishes email notification events to the shared SQS email queue consumed
 * by the email-service Lambda.
 *
 * Publish failures are surfaced so the email outbox publisher can apply retry
 * and dead-letter logic. When the queue URL is not configured, publish is a no-op.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmailNotificationPublisher {

    private final ObjectProvider<SqsClient> sqsClientProvider;
    private final EmailProperties emailProperties;
    private final ObjectMapper objectMapper;

    /**
     * Publishes an email event to the SQS queue.
     *
     * @param to      recipient email address
     * @param subject email subject line
     * @param body    plain text body
     */
    public void publish(String to, String subject, String body) {
        String queueUrl = emailProperties.getQueueUrl();
        if (queueUrl == null || queueUrl.isBlank()) {
            log.debug("Email queue URL not configured - skipping email to {}", to);
            return;
        }

        SqsClient sqsClient = sqsClientProvider.getIfAvailable();
        if (sqsClient == null) {
            String message = "SQS client unavailable for email publish";
            log.error("{} - recipient={}", message, to);
            throw new IllegalStateException(message);
        }

        try {
            String payload = objectMapper.writeValueAsString(Map.of(
                    "to", to,
                    "subject", subject,
                    "body", body));
            sqsClient.sendMessage(SendMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .messageBody(payload)
                    .build());
            log.debug("Email notification queued for {}", to);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize email notification for {}: {}", to, e.getMessage());
            throw new IllegalStateException("Failed to serialize email notification payload", e);
        } catch (Exception e) {
            log.error("Failed to queue email notification for {}: {}", to, e.getMessage());
            throw new IllegalStateException("Failed to queue email notification", e);
        }
    }
}
