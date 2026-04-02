package com.scrooge.clientservice.service;

import com.scrooge.clientservice.config.LogProperties;
import com.scrooge.clientservice.entity.LogOutboxEntity;
import com.scrooge.clientservice.repository.LogOutboxRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequestEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResponse;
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
    private static final int SQS_BATCH_MAX = 10;

    private final LogOutboxRepository outboxRepository;
    private final ObjectProvider<SqsClient> sqsClientProvider;
    private final LogProperties logProperties;

    @Scheduled(fixedDelayString = "${client-service.log.outbox.interval-ms:1000}")
    @Transactional
    public void publishPending() {
        String queueUrl = logProperties.getSqs().getQueueUrl();
        if (queueUrl == null || queueUrl.isBlank()) {
            log.warn("Log outbox publishing skipped: queue URL is not configured");
            return;
        }
        SqsClient sqsClient = sqsClientProvider.getIfAvailable();
        if (sqsClient == null) {
            log.warn("Log outbox publishing skipped: SQS client is unavailable");
            return;
        }

        int batchSize = logProperties.getOutbox().getBatchSize();
        // Repository query uses FOR UPDATE SKIP LOCKED for safe concurrent publishers.
        List<LogOutboxEntity> batch = outboxRepository.findNextPendingBatch(batchSize);
        if (batch.isEmpty()) {
            return;
        }

        String dlqQueueUrl = logProperties.getSqs().getDlqQueueUrl();
        for (int offset = 0; offset < batch.size(); offset += SQS_BATCH_MAX) {
            List<LogOutboxEntity> slice = batch.subList(offset, Math.min(offset + SQS_BATCH_MAX, batch.size()));
            publishSlice(queueUrl, dlqQueueUrl, sqsClient, slice);
        }
    }

    private void publishSlice(String queueUrl, String dlqQueueUrl, SqsClient sqsClient, List<LogOutboxEntity> slice) {
        Map<String, LogOutboxEntity> byEntryId = new HashMap<>();
        List<SendMessageBatchRequestEntry> entries = new ArrayList<>(slice.size());
        for (LogOutboxEntity entity : slice) {
            String entryId = String.valueOf(entity.getId());
            byEntryId.put(entryId, entity);
            entries.add(SendMessageBatchRequestEntry.builder()
                .id(entryId)
                .messageBody(entity.getPayload())
                .build());
        }

        try {
            SendMessageBatchResponse response = sqsClient.sendMessageBatch(SendMessageBatchRequest.builder()
                .queueUrl(queueUrl)
                .entries(entries)
                .build());

            if (response.successful() != null) {
                response.successful().forEach(ok -> outboxRepository.delete(byEntryId.get(ok.id())));
            }

            if (response.failed() != null) {
                response.failed().forEach(fail -> {
                    LogOutboxEntity entity = byEntryId.get(fail.id());
                    if (entity != null) {
                        markFailed(entity, fail.message(), dlqQueueUrl, sqsClient);
                    }
                });
            }
        } catch (Exception e) {
            String message = e.getMessage();
            for (LogOutboxEntity entity : slice) {
                markFailed(entity, message, dlqQueueUrl, sqsClient);
            }
        }
    }

    private void markFailed(LogOutboxEntity entity, String errorMessage, String dlqQueueUrl, SqsClient sqsClient) {
        int nextRetry = entity.getRetryCount() + 1;
        entity.setRetryCount(nextRetry);

        int maxRetries = Math.max(1, logProperties.getOutbox().getMaxRetries());
        if (nextRetry >= maxRetries) {
            if (dlqQueueUrl != null && !dlqQueueUrl.isBlank()) {
                try {
                    sqsClient.sendMessage(SendMessageRequest.builder()
                        .queueUrl(dlqQueueUrl)
                        .messageBody(entity.getPayload())
                        .build());
                    outboxRepository.delete(entity);
                    log.error("Log outbox id={} reached max retries ({}), moved to DLQ", entity.getId(), nextRetry);
                    return;
                } catch (Exception dlqEx) {
                    String combined = "max retries reached; DLQ publish failed: " + dlqEx.getMessage();
                    entity.setLastError(trimError(combined));
                }
            } else {
                entity.setLastError(trimError("max retries reached and DLQ queue URL is not configured"));
            }
        } else {
            entity.setLastError(trimError(errorMessage));
        }

        long delayMs = computeBackoffWithJitterMs(nextRetry);
        entity.setNextAttemptAt(Instant.now().plusMillis(delayMs));
        outboxRepository.save(entity);
        log.warn("Failed to publish log outbox id={}, retry={}, nextAttemptInMs={}: {}",
            entity.getId(), nextRetry, delayMs, errorMessage);
    }

    private long computeBackoffWithJitterMs(int retryCount) {
        long baseMs = Math.max(1L, logProperties.getOutbox().getBackoffBaseMs());
        long maxMs = Math.max(baseMs, logProperties.getOutbox().getBackoffMaxMs());

        int exponent = Math.max(0, retryCount - 1);
        if (exponent > 30) {
            exponent = 30;
        }
        long multiplier = 1L << exponent;

        long exponentialDelay;
        try {
            exponentialDelay = Math.multiplyExact(baseMs, multiplier);
        } catch (ArithmeticException overflow) {
            exponentialDelay = Long.MAX_VALUE;
        }
        long boundedDelay = Math.min(maxMs, exponentialDelay);

        double jitterRatio = logProperties.getOutbox().getBackoffJitterRatio();
        if (jitterRatio < 0.0) {
            jitterRatio = 0.0;
        } else if (jitterRatio > 1.0) {
            jitterRatio = 1.0;
        }

        long jitterRange = (long) (boundedDelay * jitterRatio);
        if (jitterRange <= 0L) {
            return boundedDelay;
        }

        long jitter = ThreadLocalRandom.current().nextLong(-jitterRange, jitterRange + 1);
        long withJitter = boundedDelay + jitter;
        return Math.max(0L, withJitter);
    }

    private String trimError(String errorMessage) {
        if (errorMessage == null) {
            return null;
        }
        return errorMessage.length() > 4096 ? errorMessage.substring(0, 4096) : errorMessage;
    }
}
