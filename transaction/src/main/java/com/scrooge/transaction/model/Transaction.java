package com.scrooge.transaction.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Transaction {

    private String transactionId;
    private String clientId;
    private String accountId;

    /** Owning CRM agent (optional; e.g. Cognito sub). Can be set from CSV ingest. */
    private String agentId;
    private TransactionType type;
    private BigDecimal amount;
    private LocalDate date;
    private TransactionStatus status;

    /** Epoch milliseconds — sort key on the main table and on ClientTimeIndex GSI. */
    private Long timestamp;

    /**
     * ISO 3166-1 alpha-2 country code (e.g. "SG", "US").
     * Used by the geo-shift anomaly signal.
     */
    private String country;

    // ── Risk / fraud fields (written by FraudDetectionHandler) ──────────────

    /** Risk score 0–100 assigned by anomaly detection. Null until evaluated. */
    private Integer riskScore;

    /** Comma-separated trigger signals, e.g. "Z_SCORE,VELOCITY". Null until evaluated. */
    private String triggeredSignals;

    public enum TransactionType {
        D, // Deposit
        W  // Withdrawal
    }

    public enum TransactionStatus {
        COMPLETED,
        PENDING,
        FAILED,
        APPROVED,       // Passed fraud check
        PENDING_REVIEW, // Flagged, awaiting agent decision
        REJECTED        // Blocked by agent
    }
}
