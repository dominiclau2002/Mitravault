package com.example.account.dto;

import java.time.LocalDate;

import com.example.account.enums.AccountStatus;
import com.example.account.enums.AccountType;
import com.example.account.enums.Currency;

import lombok.Data;

@Data
public class AccountResponseDTO {
    private String accountID;
    private String clientID;
    private String agentID;
    private AccountType accountType;
    private AccountStatus accountStatus;
    private LocalDate openingDate;
    private double initialDeposit;
    private Currency currency;
    private int branchID;
}