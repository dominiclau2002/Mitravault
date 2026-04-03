package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.api.InboxMetricsResponse;
import com.scrooge.clientservice.entity.ReassignmentInboxStatus;
import com.scrooge.clientservice.repository.ClientReassignmentInboxRepository;
import com.scrooge.clientservice.repository.GdprErasureJobRepository;
import com.scrooge.clientservice.service.InboxMetricsService;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InboxMetricsServiceTest {

    @Mock
    private ClientReassignmentInboxRepository inboxRepository;
    @Mock
    private GdprErasureJobRepository gdprErasureJobRepository;

    private InboxMetricsService metricsService;

    @BeforeEach
    void setUp() {
        metricsService = new InboxMetricsService(inboxRepository, gdprErasureJobRepository);
    }

    @Test
    void snapshotComputesReassignmentAndGdprDeadLetterCounts() {
        Instant oldest = Instant.now().minusSeconds(65 * 60L);
        when(inboxRepository.countByStatus(ReassignmentInboxStatus.DEAD_LETTER)).thenReturn(4L);
        when(gdprErasureJobRepository.countByDeadLetteredTrue()).thenReturn(3L);
        when(inboxRepository.countByStatusAndNextAttemptAtLessThanEqual(
                eq(ReassignmentInboxStatus.FAILED), any(Instant.class))).thenReturn(2L);
        when(inboxRepository.findOldestProcessedAtByStatus(ReassignmentInboxStatus.DEAD_LETTER))
                .thenReturn(Optional.of(oldest));

        InboxMetricsResponse response = metricsService.snapshot();

        assertEquals(4L, response.reassignmentDeadLetterCount());
        assertEquals(3L, response.gdprDeadLetterCount());
        assertEquals(7L, response.totalDeadLetterCount());
        assertEquals(2L, response.reassignmentFailedDueCount());
        assertTrue(response.oldestReassignmentDeadLetterAgeMinutes() >= 65L);
        assertTrue(response.observedAt() != null && !response.observedAt().isBlank());
    }

    @Test
    void snapshotReturnsZeroAgeWhenNoDeadLetterRowsExist() {
        when(inboxRepository.countByStatus(ReassignmentInboxStatus.DEAD_LETTER)).thenReturn(0L);
        when(gdprErasureJobRepository.countByDeadLetteredTrue()).thenReturn(0L);
        when(inboxRepository.countByStatusAndNextAttemptAtLessThanEqual(
                eq(ReassignmentInboxStatus.FAILED), any(Instant.class))).thenReturn(0L);
        when(inboxRepository.findOldestProcessedAtByStatus(ReassignmentInboxStatus.DEAD_LETTER))
                .thenReturn(Optional.empty());

        InboxMetricsResponse response = metricsService.snapshot();

        assertEquals(0L, response.reassignmentDeadLetterCount());
        assertEquals(0L, response.gdprDeadLetterCount());
        assertEquals(0L, response.totalDeadLetterCount());
        assertEquals(0L, response.reassignmentFailedDueCount());
        assertEquals(0L, response.oldestReassignmentDeadLetterAgeMinutes());
    }
}
