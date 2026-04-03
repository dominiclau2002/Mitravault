package com.scrooge.clientservice.api;

/**
 * Monitoring snapshot for inbox processing health.
 */
public record InboxMetricsResponse(
        long reassignmentDeadLetterCount,
        long gdprDeadLetterCount,
        long totalDeadLetterCount,
        long oldestReassignmentDeadLetterAgeMinutes,
        long reassignmentFailedDueCount,
        String observedAt
) {
}
