package com.example.account.exception;

public abstract class AccountServiceException extends RuntimeException {
    protected AccountServiceException(String message) {
        super(message);
    }
}
