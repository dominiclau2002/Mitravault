package com.scrooge.clientservice.service;

import com.scrooge.clientservice.config.LogProperties;
import com.scrooge.clientservice.entity.LogOutboxEntity;
import com.scrooge.clientservice.repository.LogOutboxRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
            return;
        }
        SqsClient sqsClient = sqsClientProvider.getIfAvailable();
        if (sqsClient == null) {
            return;
        }

        int batchSize = logProperties.getOutbox().getBatchSize();
        // Repository query uses FOR UPDATE SKIP LOCKED for safe concurrent publishers.
        List<LogOutboxEntity> batch = outboxRepository.findNextPendingBatch(batchSize);
        if (batch.isEmpty()) {
            return;
        }

        // TODO: add max retry limit, exponential backoff + jitter, and deadletter queue
        for (int offset = 0; offset < batch.size(); offset += SQS_BATCH_MAX) {
            List<LogOutboxEntity> slice = batch.subList(offset, Math.min(offset + SQS_BATCH_MAX, batch.size()));
            publishSlice(queueUrl, sqsClient, slice);
        }
    }

    private void publishSlice(String queueUrl, SqsClient sqsClient, List<LogOutboxEntity> slice) {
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
                        markFailed(entity, fail.message());
                    }
                });
            }
        } catch (Exception e) {
            String message = e.getMessage();
            for (LogOutboxEntity entity : slice) {
                markFailed(entity, message);
            }
        }
    }

    private void markFailed(LogOutboxEntity entity, String errorMessage) {
        int nextRetry = entity.getRetryCount() + 1;
        entity.setRetryCount(nextRetry);
        String errMsg = errorMessage;
        entity.setLastError(errMsg != null && errMsg.length() > 4096 ? errMsg.substring(0, 4096) : errMsg);
        outboxRepository.save(entity);
        log.warn("Failed to publish log outbox id={}, retry={}: {}", entity.getId(), nextRetry, errorMessage);
    }
}
