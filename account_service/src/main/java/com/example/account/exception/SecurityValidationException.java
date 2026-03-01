package com.example.account.exception;

public class SecurityValidationException extends AccountServiceException {
    public SecurityValidationException(String message) {
        super(message);
    }
}
