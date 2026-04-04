package com.scrooge.transaction.dto;

import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.model.Transaction.TransactionType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public class TransactionDto {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request body for creating a new transaction")
    public static class CreateRequest {

        @NotBlank(message = "clientId is required")
        @Schema(description = "Bank client ID", example = "client-123", requiredMode = Schema.RequiredMode.REQUIRED)
        private String clientId;

        @Schema(description = "Bank account ID", example = "acct-456")
        private String accountId;

        @Schema(description = "CRM agent ID (Cognito sub)", example = "agent-789")
        private String agentId;

        @NotNull(message = "type is required (D or W)")
        @Schema(description = "D = Deposit, W = Withdrawal", example = "D", requiredMode = Schema.RequiredMode.REQUIRED)
        private TransactionType type;

        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.01", message = "amount must be greater than 0")
        @Digits(integer = 15, fraction = 2, message = "amount must have at most 2 decimal places")
        @Schema(description = "Transaction amount (max 2 decimal places)", example = "1500.50", requiredMode = Schema.RequiredMode.REQUIRED)
        private BigDecimal amount;

        @NotNull(message = "date is required")
        @PastOrPresent(message = "date cannot be in the future")
        @Schema(description = "Transaction date (ISO 8601, must not be in the future)", example = "2025-03-15", requiredMode = Schema.RequiredMode.REQUIRED)
        private LocalDate date;

        @NotNull(message = "status is required")
        @Schema(description = "Initial transaction status", example = "COMPLETED", requiredMode = Schema.RequiredMode.REQUIRED)
        private TransactionStatus status;

        @Schema(description = "ISO 3166-1 alpha-2 country code — defaults to SG if omitted", example = "SG")
        private String country;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Transaction response payload")
    public static class Response {
        @Schema(description = "Transaction ID (UUID)", example = "a1b2c3d4-e5f6-7890-abcd-ef1234567890")
        private String id;

        @Schema(description = "Bank client ID", example = "client-123")
        private String clientId;

        @Schema(description = "Bank account ID", example = "acct-456")
        private String accountId;

        @Schema(description = "CRM agent ID", example = "agent-789")
        private String agentId;

        @Schema(description = "D = Deposit, W = Withdrawal", example = "D")
        private TransactionType type;

        @Schema(description = "Transaction amount", example = "1500.50")
        private BigDecimal amount;

        @Schema(description = "Transaction date (ISO 8601)", example = "2025-03-15")
        private LocalDate date;

        @Schema(description = "Transaction status", example = "COMPLETED")
        private TransactionStatus status;

        @Schema(description = "ISO 3166-1 alpha-2 country code", example = "SG")
        private String country;

        @Schema(description = "Creation timestamp (epoch milliseconds)", example = "1741996800000")
        private Long createdAt;

        @Schema(description = "Fraud risk score 0–100 (null until anomaly detection runs)", example = "42")
        private Integer riskScore;

        @Schema(description = "Comma-separated anomaly signals that fired (null until evaluated)", example = "Z_SCORE,VELOCITY")
        private String triggeredSignals;

        @Schema(description = "Plain-English AI fraud explanation from Bedrock (null until generated)")
        private String aiExplanation;

        @Schema(description = "Epoch milliseconds when the AI explanation was generated", example = "1741996900000")
        private Long aiExplanationGeneratedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Cursor-paged list of all transactions (ADMIN / ROOT_ADMIN only)")
    public static class AdminListResponse {
        private List<Response> items;
        private String nextCursor;
    }
}
