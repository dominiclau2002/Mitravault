package com.example.account.helper;


import com.example.account.enums.AccountStatus;
import com.example.account.enums.AccountType;
import com.example.account.enums.Currency;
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
        switch (currency) {
            case "USD":
                return Currency.USD;
            case "AUD":
                return Currency.AUD;
            case "CAD":
                return Currency.CAD;
            case "EUR":
                return Currency.EUR;
            case "GBP":
                return Currency.GBP;
            case "JPY":
                return Currency.JPY;
            case "NZD":
                return Currency.NZD;
            case "SEK":
                return Currency.SEK;
            case "SGD":
                return Currency.SGD;
            case "CHF":
                return Currency.CHF;
            default:
                return Currency.OTHER;
        }
    }
    
}
