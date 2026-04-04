package com.scrooge.transaction.dto;

import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.model.Transaction.TransactionType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

public class FraudReviewDto {

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request body for resolving a flagged transaction")
    public static class ResolveRequest {

        @NotNull(message = "action is required (APPROVE, BLOCK, or EMAIL_NOTIFY)")
        @Schema(
            description = "Agent decision: APPROVE clears the flag, BLOCK rejects the transaction, EMAIL_NOTIFY alerts the client via email",
            example = "APPROVE",
            requiredMode = Schema.RequiredMode.REQUIRED
        )
        private ResolutionAction action;

        @Schema(description = "Optional agent note logged alongside the decision", example = "Verified with client directly")
        private String note;

        public enum ResolutionAction {
            APPROVE,
            BLOCK,
            EMAIL_NOTIFY
        }
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "A transaction awaiting agent fraud review")
    public static class PendingResponse {
        @Schema(description = "Transaction ID (UUID)", example = "a1b2c3d4-e5f6-7890-abcd-ef1234567890")
        private String          id;

        @Schema(description = "Bank client ID", example = "client-123")
        private String          clientId;

        @Schema(description = "CRM agent ID", example = "agent-789")
        private String          agentId;

        @Schema(description = "D = Deposit, W = Withdrawal", example = "W")
        private TransactionType type;

        @Schema(description = "Transaction amount", example = "9500.00")
        private BigDecimal      amount;

        @Schema(description = "Transaction date (ISO 8601)", example = "2025-03-15")
        private LocalDate       date;

        @Schema(description = "Transaction status — will be PENDING_REVIEW for items in this list", example = "PENDING_REVIEW")
        private TransactionStatus status;

        @Schema(description = "ISO 3166-1 alpha-2 country code", example = "US")
        private String          country;

        @Schema(description = "Creation timestamp (epoch milliseconds)", example = "1741996800000")
        private Long            createdAt;

        @Schema(description = "Fraud risk score 0–100", example = "87")
        private Integer         riskScore;

        @Schema(description = "Human-readable risk level: LOW, MEDIUM, or HIGH", example = "HIGH")
        private String          riskLevel;

        @Schema(description = "Comma-separated anomaly signals that fired", example = "Z_SCORE,VELOCITY")
        private String          triggeredSignals;
    }
}
