package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.clientservice.config.ReassignmentProperties;
import com.scrooge.clientservice.entity.ClientReassignmentInboxEntity;
import com.scrooge.clientservice.entity.ReassignmentInboxStatus;
import com.scrooge.clientservice.repository.ClientReassignmentInboxRepository;
import com.scrooge.clientservice.service.ClientReassignmentService;
import com.scrooge.clientservice.service.ReassignmentInboxProcessor;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ReassignmentInboxProcessorTest {

    @Mock
    private ClientReassignmentInboxRepository inboxRepository;

    @Mock
    private ClientReassignmentService reassignmentService;

    private ReassignmentInboxProcessor processor;
    private ReassignmentProperties properties;

    @BeforeEach
    void setUp() {
        properties = new ReassignmentProperties();
        properties.setProcessorBatchSize(50);
        properties.setMaxRetries(3);
        properties.setBackoffBaseMs(10);
        properties.setBackoffMaxMs(50);
        properties.setBackoffJitterRatio(0.0);
        processor = new ReassignmentInboxProcessor(inboxRepository, reassignmentService, properties, new ObjectMapper());
    }

    @Test
    void successfulProcessingMarksRowProcessed() {
        ClientReassignmentInboxEntity row = pending("evt-1");
        when(inboxRepository.findNextDueBatch(50)).thenReturn(List.of(row));
        when(reassignmentService.reassign(any())).thenReturn(4);

        processor.processDueInboxRows();

        assertEquals(ReassignmentInboxStatus.PROCESSED, row.getStatus());
        assertEquals(4, row.getReassignedCount());
        assertNotNull(row.getProcessedAt());
        verify(inboxRepository).save(row);
    }

    @Test
    void failureSchedulesRetry() {
        ClientReassignmentInboxEntity row = pending("evt-2");
        when(inboxRepository.findNextDueBatch(50)).thenReturn(List.of(row));
        when(reassignmentService.reassign(any())).thenThrow(new RuntimeException("boom"));

        processor.processDueInboxRows();

        assertEquals(ReassignmentInboxStatus.FAILED, row.getStatus());
        assertEquals(1, row.getRetryCount());
        verify(inboxRepository).save(row);
    }

    @Test
    void repeatedFailuresIncrementRetryCountAndDeadLetterAtThreshold() {
        properties.setMaxRetries(3);
        ClientReassignmentInboxEntity row = pending("evt-repeated-fail");
        when(inboxRepository.findNextDueBatch(50)).thenReturn(List.of(row));
        when(reassignmentService.reassign(any())).thenThrow(new RuntimeException("boom"));

        processor.processDueInboxRows();
        assertEquals(1, row.getRetryCount());
        assertEquals(ReassignmentInboxStatus.FAILED, row.getStatus());
        assertEquals(null, row.getProcessedAt());

        processor.processDueInboxRows();
        assertEquals(2, row.getRetryCount());
        assertEquals(ReassignmentInboxStatus.FAILED, row.getStatus());
        assertEquals(null, row.getProcessedAt());

        processor.processDueInboxRows();
        assertEquals(3, row.getRetryCount());
        assertEquals(ReassignmentInboxStatus.DEAD_LETTER, row.getStatus());
        assertNotNull(row.getProcessedAt());
    }

    @Test
    void maxRetriesMarksDeadLetter() {
        ClientReassignmentInboxEntity row = pending("evt-3");
        row.setRetryCount(2);
        when(inboxRepository.findNextDueBatch(50)).thenReturn(List.of(row));
        when(reassignmentService.reassign(any())).thenThrow(new RuntimeException("boom"));

        processor.processDueInboxRows();

        assertEquals(ReassignmentInboxStatus.DEAD_LETTER, row.getStatus());
        assertEquals(3, row.getRetryCount());
        assertNotNull(row.getProcessedAt());
        verify(inboxRepository).save(row);
    }

    @Test
    void noDueRowsNoOps() {
        when(inboxRepository.findNextDueBatch(50)).thenReturn(List.of());

        processor.processDueInboxRows();

        verify(reassignmentService, never()).reassign(any());
        verify(inboxRepository, never()).save(any());
    }

    @Test
    void cleanupRemovesProcessedRowsOlderThanRetention() {
        properties.setProcessedRetentionDays(30);
        when(inboxRepository.deleteProcessedOlderThan(any())).thenReturn(5);

        processor.cleanupProcessedRows();

        verify(inboxRepository).deleteProcessedOlderThan(any());
    }

    @Test
    void malformedInboxPayloadSchedulesRetry() {
        ClientReassignmentInboxEntity row = pending("evt-bad-json");
        row.setMessageBody("{\"eventId\"");
        when(inboxRepository.findNextDueBatch(50)).thenReturn(List.of(row));

        processor.processDueInboxRows();

        assertEquals(ReassignmentInboxStatus.FAILED, row.getStatus());
        assertEquals(1, row.getRetryCount());
        verify(reassignmentService, never()).reassign(any());
        verify(inboxRepository).save(row);
    }

    @Test
    void nullErrorMessageFallsBackToDefault() {
        ClientReassignmentInboxEntity row = pending("evt-null-msg");
        when(inboxRepository.findNextDueBatch(50)).thenReturn(List.of(row));
        when(reassignmentService.reassign(any())).thenThrow(new RuntimeException((String) null));

        processor.processDueInboxRows();

        assertEquals("Unknown reassignment error", row.getLastError());
        assertEquals(ReassignmentInboxStatus.FAILED, row.getStatus());
    }

    @Test
    void failedRetryWithZeroJitterUsesDeterministicBackoffWithinBounds() {
        properties.setBackoffBaseMs(25);
        properties.setBackoffMaxMs(40);
        properties.setBackoffJitterRatio(0.0);
        ClientReassignmentInboxEntity row = pending("evt-backoff");
        Instant before = Instant.now();
        when(inboxRepository.findNextDueBatch(50)).thenReturn(List.of(row));
        when(reassignmentService.reassign(any())).thenThrow(new RuntimeException("boom"));

        processor.processDueInboxRows();

        Instant lowerBound = before.plusMillis(25);
        Instant upperBound = before.plusMillis(40).plusSeconds(1);
        assertTrue(!row.getNextAttemptAt().isBefore(lowerBound));
        assertTrue(!row.getNextAttemptAt().isAfter(upperBound));
    }

    @Test
    void processorBatchSizeBelowOneIsClamped() {
        properties.setProcessorBatchSize(0);
        when(inboxRepository.findNextDueBatch(1)).thenReturn(List.of());

        processor.processDueInboxRows();

        verify(inboxRepository).findNextDueBatch(1);
    }

    @Test
    void cleanupRetentionBelowOneDayIsClamped() {
        properties.setProcessedRetentionDays(0);
        when(inboxRepository.deleteProcessedOlderThan(any())).thenReturn(0);

        processor.cleanupProcessedRows();

        verify(inboxRepository).deleteProcessedOlderThan(argThat(cutoff ->
                cutoff.isBefore(Instant.now().minus(Duration.ofHours(23)))));
    }

    @Test
    void maxRetriesBelowOneDeadLettersOnFirstFailure() {
        properties.setMaxRetries(0);
        ClientReassignmentInboxEntity row = pending("evt-min-retry");
        when(inboxRepository.findNextDueBatch(50)).thenReturn(List.of(row));
        when(reassignmentService.reassign(any())).thenThrow(new RuntimeException("boom"));

        processor.processDueInboxRows();

        assertEquals(ReassignmentInboxStatus.DEAD_LETTER, row.getStatus());
        assertEquals(1, row.getRetryCount());
    }

    private static ClientReassignmentInboxEntity pending(String eventId) {
        ClientReassignmentInboxEntity row = new ClientReassignmentInboxEntity();
        row.setEventId(eventId);
        row.setMessageBody("""
                {"eventId":"%s","disabledAgentId":"agent-x","replacementAgentIds":["agent-a"],"changedBy":"admin-1","changeReason":"agent_disabled"}
                """.formatted(eventId));
        row.setStatus(ReassignmentInboxStatus.PENDING);
        row.setRetryCount(0);
        row.setNextAttemptAt(Instant.now());
        row.setProcessedAt(null);
        row.setReassignedCount(0);
        return row;
    }
}
