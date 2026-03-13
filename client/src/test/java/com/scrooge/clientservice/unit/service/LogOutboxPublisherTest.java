package com.scrooge.clientservice.unit.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.config.LogProperties;
import com.scrooge.clientservice.entity.LogOutboxEntity;
import com.scrooge.clientservice.repository.LogOutboxRepository;
import com.scrooge.clientservice.service.LogOutboxPublisher;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.BatchResultErrorEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResponse;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResultEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;

@ExtendWith(MockitoExtension.class)
class LogOutboxPublisherTest {

    @Mock
    private LogOutboxRepository outboxRepository;

    @Mock
    private ObjectProvider<SqsClient> sqsClientProvider;

    @Mock
    private SqsClient sqsClient;

    private LogProperties logProperties;
    private LogOutboxPublisher publisher;

    @BeforeEach
    void setUp() {
        logProperties = new LogProperties();
        logProperties.getSqs().setQueueUrl("http://localstack:4566/000000000000/client-audit-log");
        logProperties.getSqs().setDlqQueueUrl("http://localstack:4566/000000000000/client-audit-log-dlq");
        logProperties.getOutbox().setBatchSize(25);
        logProperties.getOutbox().setMaxRetries(3);
        logProperties.getOutbox().setBackoffBaseMs(10);
        logProperties.getOutbox().setBackoffMaxMs(50);
        logProperties.getOutbox().setBackoffJitterRatio(0.0);
        publisher = new LogOutboxPublisher(outboxRepository, sqsClientProvider, logProperties);
        when(sqsClientProvider.getIfAvailable()).thenReturn(sqsClient);
    }

    @Test
    void publishesInSqsBatchesOfTenAndDeletesSuccessfulRows() {
        List<LogOutboxEntity> batch = List.of(
            entity(1L), entity(2L), entity(3L), entity(4L), entity(5L),
            entity(6L), entity(7L), entity(8L), entity(9L), entity(10L),
            entity(11L), entity(12L)
        );
        when(outboxRepository.findNextPendingBatch(25)).thenReturn(batch);
        when(sqsClient.sendMessageBatch(any(SendMessageBatchRequest.class)))
            .thenReturn(successResponse(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L))
            .thenReturn(successResponse(11L, 12L));

        publisher.publishPending();

        verify(sqsClient, times(2)).sendMessageBatch(any(SendMessageBatchRequest.class));
        verify(outboxRepository, times(12)).delete(any(LogOutboxEntity.class));
    }

    @Test
    void failedRowsAreRetriedAndSaved() {
        LogOutboxEntity ok = entity(21L);
        LogOutboxEntity failed = entity(22L);
        when(outboxRepository.findNextPendingBatch(25)).thenReturn(List.of(ok, failed));
        BatchResultErrorEntry failedEntry = BatchResultErrorEntry.builder()
            .id("22")
            .message("temporary sqs error")
            .build();
        SendMessageBatchResponse response = SendMessageBatchResponse.builder()
            .successful(SendMessageBatchResultEntry.builder().id("21").build())
            .failed(failedEntry)
            .build();
        when(sqsClient.sendMessageBatch(any(SendMessageBatchRequest.class))).thenReturn(response);

        publisher.publishPending();

        verify(outboxRepository).delete(ok);
        verify(outboxRepository).save(argThat(entity ->
            entity.getId().equals(22L)
                && entity.getRetryCount() == 1
                && entity.getNextAttemptAt() != null
                && entity.getLastError() != null
                && entity.getLastError().contains("temporary sqs error")));
    }

    @Test
    void maxRetriesMovesMessageToDlqAndDeletesOutboxRow() {
        LogOutboxEntity failed = entity(31L);
        failed.setRetryCount(2); // next failure reaches maxRetries=3
        when(outboxRepository.findNextPendingBatch(25)).thenReturn(List.of(failed));
        BatchResultErrorEntry failedEntry = BatchResultErrorEntry.builder()
            .id("31")
            .message("permanent failure")
            .build();
        SendMessageBatchResponse response = SendMessageBatchResponse.builder()
            .failed(failedEntry)
            .build();
        when(sqsClient.sendMessageBatch(any(SendMessageBatchRequest.class))).thenReturn(response);
        doReturn(SendMessageResponse.builder().messageId("m-1").build())
            .when(sqsClient)
            .sendMessage(any(SendMessageRequest.class));

        publisher.publishPending();

        verify(sqsClient).sendMessage(argThat((SendMessageRequest req) ->
            req.queueUrl().equals("http://localstack:4566/000000000000/client-audit-log-dlq")
                && req.messageBody() != null));
        verify(outboxRepository).delete(failed);
    }

    private static SendMessageBatchResponse successResponse(Long... ids) {
        List<SendMessageBatchResultEntry> successful = new java.util.ArrayList<>();
        for (Long id : ids) {
            successful.add(SendMessageBatchResultEntry.builder().id(String.valueOf(id)).build());
        }
        return SendMessageBatchResponse.builder().successful(successful).build();
    }

    private static LogOutboxEntity entity(Long id) {
        LogOutboxEntity e = new LogOutboxEntity("{\"id\":" + id + "}");
        e.setId(id);
        return e;
    }
}
