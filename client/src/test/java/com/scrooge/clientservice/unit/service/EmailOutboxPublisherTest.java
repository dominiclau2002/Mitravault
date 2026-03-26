package com.scrooge.clientservice.unit.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.config.EmailOutboxProperties;
import com.scrooge.clientservice.entity.EmailOutboxEntity;
import com.scrooge.clientservice.repository.EmailOutboxRepository;
import com.scrooge.clientservice.service.EmailMessage;
import com.scrooge.clientservice.service.EmailOutboxPublisher;
import com.scrooge.clientservice.service.EmailTransport;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class EmailOutboxPublisherTest {

    @Mock
    private EmailOutboxRepository emailOutboxRepository;

    @Mock
    private EmailTransport emailTransport;

    private EmailOutboxProperties properties;
    private EmailOutboxPublisher publisher;

    @BeforeEach
    void setUp() {
        properties = new EmailOutboxProperties();
        properties.setBatchSize(25);
        properties.setMaxRetries(3);
        properties.setBackoffBaseMs(10);
        properties.setBackoffMaxMs(50);
        properties.setBackoffJitterRatio(0.0);
        publisher = new EmailOutboxPublisher(emailOutboxRepository, emailTransport, properties);
    }

    @Test
    void sendSuccessDeletesOutboxRow() {
        EmailOutboxEntity row = row(11L, 0);
        when(emailOutboxRepository.findNextPendingBatch(25)).thenReturn(List.of(row));

        publisher.publishPending();

        verify(emailTransport).send(any(EmailMessage.class));
        verify(emailOutboxRepository).delete(row);
    }

    @Test
    void sendFailureSchedulesRetry() {
        EmailOutboxEntity row = row(12L, 0);
        when(emailOutboxRepository.findNextPendingBatch(25)).thenReturn(List.of(row));
        org.mockito.Mockito.doThrow(new RuntimeException("smtp timeout"))
                .when(emailTransport)
                .send(any(EmailMessage.class));

        publisher.publishPending();

        verify(emailOutboxRepository).save(argThat(saved ->
                saved.getId().equals(12L)
                        && saved.getRetryCount() == 1
                        && !saved.isDeadLettered()
                        && saved.getNextAttemptAt() != null
                        && saved.getLastError() != null
                        && saved.getLastError().contains("smtp timeout")));
    }

    @Test
    void maxRetriesMarksDeadLettered() {
        EmailOutboxEntity row = row(13L, 2); // next failure reaches maxRetries=3
        when(emailOutboxRepository.findNextPendingBatch(25)).thenReturn(List.of(row));
        org.mockito.Mockito.doThrow(new RuntimeException("smtp down"))
                .when(emailTransport)
                .send(any(EmailMessage.class));

        publisher.publishPending();

        verify(emailOutboxRepository).save(argThat(saved ->
                saved.getId().equals(13L)
                        && saved.getRetryCount() == 3
                        && saved.isDeadLettered()
                        && saved.getLastError() != null
                        && saved.getLastError().contains("smtp down")));
    }

    private static EmailOutboxEntity row(Long id, int retryCount) {
        EmailOutboxEntity row = new EmailOutboxEntity(
                88L,
                "jane.doe@example.com",
                "subject",
                "body");
        row.setId(id);
        row.setRetryCount(retryCount);
        return row;
    }
}
