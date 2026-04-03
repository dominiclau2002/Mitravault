package com.scrooge.clientservice.service;

import com.scrooge.clientservice.api.InboxMetricsResponse;
import com.scrooge.clientservice.entity.ReassignmentInboxStatus;
import com.scrooge.clientservice.repository.ClientReassignmentInboxRepository;
import com.scrooge.clientservice.repository.GdprErasureJobRepository;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Computes service-level monitoring metrics for all inbox messages.
 */
@Service
@RequiredArgsConstructor
public class InboxMetricsService {

    private final ClientReassignmentInboxRepository inboxRepository;
    private final GdprErasureJobRepository gdprErasureJobRepository;

    public InboxMetricsResponse snapshot() {
        Instant now = Instant.now();
        long reassignmentDeadLetterCount = inboxRepository.countByStatus(ReassignmentInboxStatus.DEAD_LETTER);
        long gdprDeadLetterCount = gdprErasureJobRepository.countByDeadLetteredTrue();
        long totalDeadLetterCount = reassignmentDeadLetterCount + gdprDeadLetterCount;
        long reassignmentFailedDueCount = inboxRepository
                .countByStatusAndNextAttemptAtLessThanEqual(ReassignmentInboxStatus.FAILED, now);
        long oldestReassignmentDeadLetterAgeMinutes = inboxRepository
                .findOldestProcessedAtByStatus(ReassignmentInboxStatus.DEAD_LETTER)
                .map(oldest -> Math.max(0L, Duration.between(oldest, now).toMinutes()))
                .orElse(0L);
        return new InboxMetricsResponse(
                reassignmentDeadLetterCount,
                gdprDeadLetterCount,
                totalDeadLetterCount,
                oldestReassignmentDeadLetterAgeMinutes,
                reassignmentFailedDueCount,
                now.toString());
    }
}
