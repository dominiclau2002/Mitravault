package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.api.InboxMetricsResponse;
import com.scrooge.clientservice.entity.ReassignmentInboxStatus;
import com.scrooge.clientservice.repository.ClientReassignmentInboxRepository;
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

    private InboxMetricsService metricsService;

    @BeforeEach
    void setUp() {
        metricsService = new InboxMetricsService(inboxRepository);
    }

    @Test
    void snapshotComputesDeadLetterCountOldestAgeAndFailedDueCount() {
        Instant oldest = Instant.now().minusSeconds(65 * 60L);
        when(inboxRepository.countByStatus(ReassignmentInboxStatus.DEAD_LETTER)).thenReturn(4L);
        when(inboxRepository.countByStatusAndNextAttemptAtLessThanEqual(
                eq(ReassignmentInboxStatus.FAILED), any(Instant.class))).thenReturn(2L);
        when(inboxRepository.findOldestProcessedAtByStatus(ReassignmentInboxStatus.DEAD_LETTER))
                .thenReturn(Optional.of(oldest));

        InboxMetricsResponse response = metricsService.snapshot();

        assertEquals(4L, response.deadLetterCount());
        assertEquals(2L, response.failedDueCount());
        assertTrue(response.oldestDeadLetterAgeMinutes() >= 65L);
        assertTrue(response.observedAt() != null && !response.observedAt().isBlank());
    }

    @Test
    void snapshotReturnsZeroAgeWhenNoDeadLetterRowsExist() {
        when(inboxRepository.countByStatus(ReassignmentInboxStatus.DEAD_LETTER)).thenReturn(0L);
        when(inboxRepository.countByStatusAndNextAttemptAtLessThanEqual(
                eq(ReassignmentInboxStatus.FAILED), any(Instant.class))).thenReturn(0L);
        when(inboxRepository.findOldestProcessedAtByStatus(ReassignmentInboxStatus.DEAD_LETTER))
                .thenReturn(Optional.empty());

        InboxMetricsResponse response = metricsService.snapshot();

        assertEquals(0L, response.deadLetterCount());
        assertEquals(0L, response.failedDueCount());
        assertEquals(0L, response.oldestDeadLetterAgeMinutes());
    }
}
