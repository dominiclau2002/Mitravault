package com.scrooge.clientservice.api;

/**
 * Monitoring snapshot for inbox processing health.
 */
public record InboxMetricsResponse(
        long deadLetterCount,
        long oldestDeadLetterAgeMinutes,
        long failedDueCount,
        String observedAt
) {
}
