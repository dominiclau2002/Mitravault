package com.scrooge.clientservice.unit.service;

import static org.mockito.ArgumentMatchers.any;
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
        logProperties.getOutbox().setBatchSize(25);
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
        verify(outboxRepository).save(failed);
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
