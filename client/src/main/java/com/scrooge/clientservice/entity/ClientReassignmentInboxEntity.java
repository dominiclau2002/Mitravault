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

/**
 * Persistent inbox row for one reassignment event.
 *
 * `eventId` is the idempotency key. Status/retry fields track business processing progress.
 */
@Entity
@Table(name = "client_reassignment_inbox")
@Getter
@Setter
@NoArgsConstructor
public class ClientReassignmentInboxEntity {

    @Id
    @Column(name = "event_id", nullable = false, length = 128)
    private String eventId;

    @Column(name = "message_body", nullable = false)
    private String messageBody;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "reassigned_count", nullable = false)
    private int reassignedCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ReassignmentInboxStatus status = ReassignmentInboxStatus.PENDING;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "last_error")
    private String lastError;
}
