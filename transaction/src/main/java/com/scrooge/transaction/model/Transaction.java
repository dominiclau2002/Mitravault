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

    private String id;
    private String clientId;
    private TransactionType type;
    private BigDecimal amount;
    private LocalDate date;
    private TransactionStatus status;

    public enum TransactionType {
        D, // Deposit
        W  // Withdrawal
    }

    public enum TransactionStatus {
        COMPLETED,
        PENDING,
        FAILED
    }
}
