package com.scrooge.clientservice.service;

import com.scrooge.clientservice.api.InboxMetricsResponse;
import com.scrooge.clientservice.entity.ReassignmentInboxStatus;
import com.scrooge.clientservice.repository.ClientReassignmentInboxRepository;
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

    public InboxMetricsResponse snapshot() {
        Instant now = Instant.now();
        long deadLetterCount = inboxRepository.countByStatus(ReassignmentInboxStatus.DEAD_LETTER);
        long failedDueCount = inboxRepository.countByStatusAndNextAttemptAtLessThanEqual(ReassignmentInboxStatus.FAILED, now);
        long oldestDeadLetterAgeMinutes = inboxRepository.findOldestProcessedAtByStatus(ReassignmentInboxStatus.DEAD_LETTER)
                .map(oldest -> Math.max(0L, Duration.between(oldest, now).toMinutes()))
                .orElse(0L);
        return new InboxMetricsResponse(
                deadLetterCount,
                oldestDeadLetterAgeMinutes,
                failedDueCount,
                now.toString());
    }
}
