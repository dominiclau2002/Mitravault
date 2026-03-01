package com.example.account.helper;


import account.schema.AccountStatus;
import account.schema.AccountType;

public class AccountHelpers {
    public static AccountType getAccountType(String accountType) {
        switch (accountType) {
            case "CHECKING":
                return AccountType.CHECKING;
            case "SAVINGS":
                return AccountType.SAVINGS;
            case "BUSINESS":
                return AccountType.BUSINESS;
            default:
                return AccountType.UNKNOWN;
        }
    }

     public static AccountStatus getAccountStatus(String accountStatus) {
        switch (accountStatus) {
            case "ACTIVE":
                return AccountStatus.ACTIVE;
            case "INACTIVE":
                return AccountStatus.INACTIVE;
            case "PENDING":
                return AccountStatus.PENDING;
            default:
                return AccountStatus.CLOSED;
        }
    }
}
