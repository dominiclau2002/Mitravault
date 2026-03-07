package com.example.account.dto;

import com.example.account.enums.AccountStatus;
import com.example.account.enums.AccountType;
import com.example.account.enums.Currency;

import lombok.Data;

@Data
public class AccountRequestDTO {
    private String clientID;
    private AccountType accountType;
    private AccountStatus accountStatus;
    private double initialDeposit;
    private Currency currency;    
    private int branchID;
}
