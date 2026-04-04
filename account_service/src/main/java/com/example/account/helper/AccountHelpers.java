package com.example.account.helper;


import com.example.account.enums.AccountStatus;
import com.example.account.enums.AccountType;
import com.example.account.enums.Currency;
public class AccountHelpers {
    public static AccountType getAccountType(String accountType) {
        try {
            return AccountType.valueOf(accountType);
        } catch (IllegalArgumentException | NullPointerException e) {
            return AccountType.OTHER;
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

    public static Currency getCurrency(String currency) {
        try {
            return Currency.valueOf(currency);
        } catch (IllegalArgumentException | NullPointerException e) {
            return Currency.OTHER;
        }
    }
    
}
