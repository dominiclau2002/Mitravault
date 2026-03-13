package com.scrooge.clientservice.service;

import com.scrooge.clientservice.config.LogProperties;
import com.scrooge.clientservice.entity.LogOutboxEntity;
import com.scrooge.clientservice.repository.LogOutboxRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

/**
 * Scheduled publisher for the transactional log outbox.
 *
 * Periodically polls pending outbox records and publishes them to SQS.
 * Ensures log events are reliably delivered even if SQS is temporarily
 * unavailable at the time of the original business transaction.
 *
 * Implements the transactional outbox pattern:
 * - Business transaction persists domain data and outbox entry atomically.
 * - This publisher asynchronously delivers the outbox payload to SQS.
 * - Successful publishes remove the outbox entry.
 * - Failures increment retry count and persist error details for later retry.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LogOutboxPublisher {
    private final LogOutboxRepository outboxRepository;
    private final ObjectProvider<SqsClient> sqsClientProvider;
    private final LogProperties logProperties;

    @Scheduled(fixedDelayString = "${client-service.log.outbox.interval-ms:5000}")
    @Transactional
    public void publishPending() {
        String queueUrl = logProperties.getSqs().getQueueUrl();
        if (queueUrl == null || queueUrl.isBlank()) {
            return;
        }
        SqsClient sqsClient = sqsClientProvider.getIfAvailable();
        if (sqsClient == null) {
            return;
        }

        int batchSize = logProperties.getOutbox().getBatchSize();
        // TODO: enforce row locking when fetching so that multiple instances dont publish the same rows
        List<LogOutboxEntity> batch = outboxRepository.findNextPendingBatch(batchSize);
        if (batch.isEmpty()) {
            return;
        }

        // TODO: change to SQS batch send
        // TODO: add max retry limit, exponential backoff + jitter, and deadletter queue
        for (LogOutboxEntity entity : batch) {
            try {
                sqsClient.sendMessage(SendMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .messageBody(entity.getPayload())
                        .build());
                outboxRepository.delete(entity);
            } catch (Exception e) {
                // retry
                int nextRetry = entity.getRetryCount() + 1;
                entity.setRetryCount(nextRetry);
                String errMsg = e.getMessage();
                entity.setLastError(errMsg != null && errMsg.length() > 4096 ? errMsg.substring(0, 4096) : errMsg);
                outboxRepository.save(entity);
                log.warn("Failed to publish log outbox id={}, retry={}: {}", entity.getId(), nextRetry, e.getMessage());
            }
        }
    }
}
