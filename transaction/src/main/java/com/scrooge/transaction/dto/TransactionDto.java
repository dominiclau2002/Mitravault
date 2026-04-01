package com.scrooge.transaction.dto;

import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.model.Transaction.TransactionType;
import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

public class TransactionDto {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateRequest {

        @NotBlank(message = "clientId is required")
        private String clientId;

        private String accountId;

        private String agentId;

        @NotNull(message = "type is required (D or W)")
        private TransactionType type;

        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.01", message = "amount must be greater than 0")
        @Digits(integer = 15, fraction = 2, message = "amount must have at most 2 decimal places")
        private BigDecimal amount;

        @NotNull(message = "date is required")
        @PastOrPresent(message = "date cannot be in the future")
        private LocalDate date;

        @NotNull(message = "status is required")
        private TransactionStatus status;

        /**
         * ISO 3166-1 alpha-2 country code (e.g. "SG").
         * Used by the geo-shift fraud signal. Defaults to "SG" if omitted.
         */
        private String country;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Response {
        private String id;
        private String clientId;
        private String accountId;
        private String agentId;
        private TransactionType type;
        private BigDecimal amount;
        private LocalDate date;
        private TransactionStatus status;
        private String country;
        private Long createdAt;
        private Integer riskScore;
        private String triggeredSignals;
        private String aiExplanation;
        private Long aiExplanationGeneratedAt;
    }
}
