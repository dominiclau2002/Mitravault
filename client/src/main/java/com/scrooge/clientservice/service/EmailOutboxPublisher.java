package com.scrooge.clientservice.service;

import com.scrooge.clientservice.config.EmailOutboxProperties;
import com.scrooge.clientservice.entity.EmailOutboxEntity;
import com.scrooge.clientservice.repository.EmailOutboxRepository;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Scheduled publisher for transactional email outbox rows.
 *
 * Business transactions persist email intents atomically with domain writes.
 * This publisher asynchronously sends pending rows via SMTP and applies
 * retry/backoff behavior on transient failures.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmailOutboxPublisher {
    private final EmailOutboxRepository emailOutboxRepository;
    private final EmailTransport emailTransport;
    private final EmailOutboxProperties properties;

    @Scheduled(fixedDelayString = "${client-service.email.outbox.interval-ms:1000}")
    @Transactional
    public void publishPending() {
        List<EmailOutboxEntity> batch = emailOutboxRepository.findNextPendingBatch(properties.getBatchSize());
        if (batch.isEmpty()) {
            return;
        }

        for (EmailOutboxEntity row : batch) {
            trySend(row);
        }
    }

    private void trySend(EmailOutboxEntity row) {
        try {
            emailTransport.send(new EmailMessage(row.getRecipient(), row.getSubject(), row.getBody()));
            emailOutboxRepository.delete(row);
        } catch (RuntimeException e) {
            markFailed(row, e.getMessage());
        }
    }

    private void markFailed(EmailOutboxEntity row, String errorMessage) {
        int nextRetry = row.getRetryCount() + 1;
        row.setRetryCount(nextRetry);
        row.setLastError(trimError(errorMessage));

        int maxRetries = Math.max(1, properties.getMaxRetries());
        if (nextRetry >= maxRetries) {
            row.setDeadLettered(true);
            emailOutboxRepository.save(row);
            log.error("Email outbox id={} reached max retries ({}), marked dead-lettered", row.getId(), nextRetry);
            return;
        }

        long delayMs = computeBackoffWithJitterMs(nextRetry);
        row.setNextAttemptAt(Instant.now().plusMillis(delayMs));
        emailOutboxRepository.save(row);
        log.warn("Failed to send email outbox id={}, retry={}, nextAttemptInMs={}: {}",
                row.getId(), nextRetry, delayMs, errorMessage);
    }

    private long computeBackoffWithJitterMs(int retryCount) {
        long baseMs = Math.max(1L, properties.getBackoffBaseMs());
        long maxMs = Math.max(baseMs, properties.getBackoffMaxMs());

        int exponent = Math.max(0, retryCount - 1);
        if (exponent > 30) {
            exponent = 30;
        }
        long multiplier = 1L << exponent;

        long exponentialDelay;
        try {
            exponentialDelay = Math.multiplyExact(baseMs, multiplier);
        } catch (ArithmeticException overflow) {
            exponentialDelay = Long.MAX_VALUE;
        }
        long boundedDelay = Math.min(maxMs, exponentialDelay);

        double jitterRatio = properties.getBackoffJitterRatio();
        if (jitterRatio < 0.0) {
            jitterRatio = 0.0;
        } else if (jitterRatio > 1.0) {
            jitterRatio = 1.0;
        }

        long jitterRange = (long) (boundedDelay * jitterRatio);
        if (jitterRange <= 0L) {
            return boundedDelay;
        }

        long jitter = ThreadLocalRandom.current().nextLong(-jitterRange, jitterRange + 1);
        long withJitter = boundedDelay + jitter;
        return Math.max(0L, withJitter);
    }

    private String trimError(String errorMessage) {
        if (errorMessage == null) {
            return null;
        }
        return errorMessage.length() > 4096 ? errorMessage.substring(0, 4096) : errorMessage;
    }
}
