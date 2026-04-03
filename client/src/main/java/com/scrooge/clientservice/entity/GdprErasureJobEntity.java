package com.scrooge.clientservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "gdpr_erasure_job")
@Getter
@Setter
@NoArgsConstructor
public class GdprErasureJobEntity {

    @Id
    @Column(name = "erasure_request_id", nullable = false, length = 64)
    private String erasureRequestId;

    @Column(name = "client_id", nullable = false)
    private Long clientId;

    @Column(name = "agent_id", nullable = false, length = 128)
    private String agentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private GdprErasureStatus status = GdprErasureStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "accounts_status", nullable = false)
    private GdprErasureStepStatus accountsStatus = GdprErasureStepStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "transactions_status", nullable = false)
    private GdprErasureStepStatus transactionsStatus = GdprErasureStepStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "audit_logs_status", nullable = false)
    private GdprErasureStepStatus auditLogsStatus = GdprErasureStepStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "client_status", nullable = false)
    private GdprErasureStepStatus clientStatus = GdprErasureStepStatus.PENDING;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt = Instant.now();

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "jwt_token")
    private String jwtToken;

    @Column(name = "dead_lettered", nullable = false)
    private boolean deadLettered;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @Column(name = "completed_at")
    private Instant completedAt;
}
