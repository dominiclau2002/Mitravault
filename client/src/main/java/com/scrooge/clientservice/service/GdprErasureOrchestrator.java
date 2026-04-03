package com.scrooge.clientservice.service;

import com.scrooge.clientservice.api.GdprErasureJobResponse;
import com.scrooge.clientservice.config.GdprErasureProperties;
import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.entity.GdprErasureJobEntity;
import com.scrooge.clientservice.entity.GdprErasureStatus;
import com.scrooge.clientservice.entity.GdprErasureStepStatus;
import com.scrooge.clientservice.fault.NotFoundException;
import com.scrooge.clientservice.repository.ClientRepository;
import com.scrooge.clientservice.repository.GdprErasureJobRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class GdprErasureOrchestrator {

    private final GdprErasureJobRepository jobRepository;
    private final ClientRepository clientRepository;
    private final GdprService gdprService;
    private final GdprErasureProperties properties;

    @Transactional
    public GdprErasureJobResponse enqueue(Long clientId, String agentId, String jwtToken) {
        List<GdprErasureStatus> active = List.of(GdprErasureStatus.PENDING, GdprErasureStatus.FAILED, GdprErasureStatus.IN_PROGRESS);
        GdprErasureJobEntity existing = jobRepository
                .findFirstByClientIdAndAgentIdAndStatusInOrderByCreatedAtDesc(clientId, agentId, active)
                .orElse(null);
        if (existing != null) {
            return toResponse(existing);
        }

        GdprErasureJobEntity job = new GdprErasureJobEntity();
        job.setErasureRequestId(UUID.randomUUID().toString());
        job.setClientId(clientId);
        job.setAgentId(agentId);
        job.setStatus(GdprErasureStatus.PENDING);
        job.setJwtToken(jwtToken);
        job.setAttemptCount(0);
        Instant now = Instant.now();
        job.setCreatedAt(now);
        job.setUpdatedAt(now);
        job.setNextAttemptAt(now);
        return toResponse(jobRepository.save(job));
    }

    @Transactional(readOnly = true)
    public GdprErasureJobResponse getStatus(Long clientId, String agentId, String erasureRequestId) {
        GdprErasureJobEntity job = jobRepository
                .findByErasureRequestIdAndClientIdAndAgentId(erasureRequestId, clientId, agentId)
                .orElseThrow(() -> new NotFoundException("Erasure request not found"));
        return toResponse(job);
    }

    @Scheduled(fixedDelayString = "${client-service.gdpr.erasure.interval-ms:1000}")
    @Transactional
    public void processDueJobs() {
        int limit = Math.max(1, properties.getBatchSize());
        List<GdprErasureJobEntity> jobs = jobRepository.findNextDueBatch(limit);
        for (GdprErasureJobEntity job : jobs) {
            processOne(job);
        }
    }

    private void processOne(GdprErasureJobEntity job) {
        Instant now = Instant.now();
        job.setStatus(GdprErasureStatus.IN_PROGRESS);
        job.setUpdatedAt(now);
        try {
            runStep(job, "accounts", () -> gdprService.deleteAccounts(job.getClientId(), job.getJwtToken(), job.getErasureRequestId()));
            runStep(job, "transactions", () -> gdprService.deleteTransactions(job.getClientId(), job.getJwtToken(), job.getErasureRequestId()));
            runStep(job, "audit_logs", () -> gdprService.deleteAuditLogs(job.getClientId(), job.getJwtToken(), job.getErasureRequestId()));
            runStep(job, "client_row", () -> deleteLocalClientData(job.getClientId(), job.getAgentId()));

            job.setStatus(GdprErasureStatus.COMPLETED);
            job.setCompletedAt(now);
            job.setUpdatedAt(now);
            job.setLastError(null);
            job.setDeadLettered(false);
            job.setJwtToken(null);
            jobRepository.save(job);
            log.info("GDPR erasure completed requestId={} clientId={}", job.getErasureRequestId(), job.getClientId());
        } catch (Exception e) {
            markFailed(job, e);
        }
    }

    private void runStep(GdprErasureJobEntity job, String step, Runnable action) {
        GdprErasureStepStatus status = getStepStatus(job, step);
        if (status == GdprErasureStepStatus.SUCCEEDED) {
            return;
        }
        try {
            action.run();
            setStepStatus(job, step, GdprErasureStepStatus.SUCCEEDED);
        } catch (Exception ex) {
            setStepStatus(job, step, GdprErasureStepStatus.FAILED);
            throw ex;
        }
    }

    private void markFailed(GdprErasureJobEntity job, Exception error) {
        int nextAttempt = job.getAttemptCount() + 1;
        job.setAttemptCount(nextAttempt);
        job.setLastError(error.getMessage() == null ? "Unknown GDPR erasure failure" : error.getMessage());
        job.setUpdatedAt(Instant.now());
        int maxRetries = Math.max(1, properties.getMaxRetries());
        if (nextAttempt >= maxRetries) {
            job.setStatus(GdprErasureStatus.DEAD_LETTER);
            job.setDeadLettered(true);
            job.setNextAttemptAt(Instant.now());
            jobRepository.save(job);
            log.error("GDPR erasure requestId={} reached max retries, marked DEAD_LETTER", job.getErasureRequestId());
            return;
        }
        job.setStatus(GdprErasureStatus.FAILED);
        long delayMs = computeBackoffDelayMillis(nextAttempt);
        job.setNextAttemptAt(Instant.now().plusMillis(delayMs));
        jobRepository.save(job);
        log.warn("GDPR erasure failed requestId={} retry={} nextAttemptInMs={} error={}",
                job.getErasureRequestId(), nextAttempt, delayMs, job.getLastError());
    }

    private void deleteLocalClientData(Long clientId, String agentId) {
        ClientEntity client = clientRepository.findByClientIdAndAgentId(clientId, agentId).orElse(null);
        clientRepository.deleteAssignmentHistoryByClientId(clientId);
        if (client != null) {
            clientRepository.delete(client);
        }
    }

    private long computeBackoffDelayMillis(int retryCount) {
        long baseMs = Math.max(1L, properties.getBackoffBaseMs());
        long maxMs = Math.max(baseMs, properties.getBackoffMaxMs());
        long exp;
        if (retryCount <= 1) {
            exp = baseMs;
        } else {
            int shift = Math.min(retryCount - 1, 30);
            exp = baseMs * (1L << shift);
        }
        long capped = Math.min(exp, maxMs);
        double ratio = properties.getBackoffJitterRatio();
        if (ratio <= 0d) {
            return capped;
        }
        double bounded = Math.min(ratio, 1d);
        long jitter = (long) (capped * bounded);
        long min = Math.max(0L, capped - jitter);
        long max = capped + jitter;
        return ThreadLocalRandom.current().nextLong(min, max + 1);
    }

    private static GdprErasureStepStatus getStepStatus(GdprErasureJobEntity job, String step) {
        return switch (step) {
            case "accounts" -> job.getAccountsStatus();
            case "transactions" -> job.getTransactionsStatus();
            case "audit_logs" -> job.getAuditLogsStatus();
            case "client_row" -> job.getClientStatus();
            default -> throw new IllegalArgumentException("Unknown step: " + step);
        };
    }

    private static void setStepStatus(GdprErasureJobEntity job, String step, GdprErasureStepStatus status) {
        switch (step) {
            case "accounts" -> job.setAccountsStatus(status);
            case "transactions" -> job.setTransactionsStatus(status);
            case "audit_logs" -> job.setAuditLogsStatus(status);
            case "client_row" -> job.setClientStatus(status);
            default -> throw new IllegalArgumentException("Unknown step: " + step);
        }
    }

    private static GdprErasureJobResponse toResponse(GdprErasureJobEntity entity) {
        return new GdprErasureJobResponse(
                entity.getErasureRequestId(),
                entity.getClientId(),
                entity.getStatus().name(),
                entity.getAccountsStatus().name(),
                entity.getTransactionsStatus().name(),
                entity.getAuditLogsStatus().name(),
                entity.getClientStatus().name(),
                entity.getAttemptCount(),
                entity.getLastError(),
                entity.isDeadLettered(),
                toString(entity.getCreatedAt()),
                toString(entity.getUpdatedAt()),
                toString(entity.getCompletedAt()));
    }

    private static String toString(Instant instant) {
        return instant == null ? null : instant.toString();
    }
}
