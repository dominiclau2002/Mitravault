package com.scrooge.transaction.dto;

import com.scrooge.transaction.model.Transaction.TransactionStatus;
import com.scrooge.transaction.model.Transaction.TransactionType;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

public class FraudReviewDto {

    /**
     * Request body for POST /api/fraud/{id}/resolve
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResolveRequest {

        @NotNull(message = "action is required (APPROVE, BLOCK, or SMS_NOTIFY)")
        private ResolutionAction action;

        /** Optional agent note logged alongside the decision. */
        private String note;

        public enum ResolutionAction {
            APPROVE,
            BLOCK,
            SMS_NOTIFY
        }
    }

    /**
     * Response for each pending transaction returned by GET /api/fraud/pending
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PendingResponse {
        private String          id;
        private String          clientId;
        private String          agentId;
        private TransactionType type;
        private BigDecimal      amount;
        private LocalDate       date;
        private TransactionStatus status;
        private String          country;
        private Long            createdAt;
        private Integer         riskScore;
        private String          riskLevel;     // LOW / MEDIUM / HIGH
        private String          triggeredSignals; // comma-separated e.g. "Z_SCORE,VELOCITY"
    }
}
