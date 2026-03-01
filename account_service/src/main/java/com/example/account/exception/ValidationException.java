package com.example.account.exception;

public class ValidationException extends AccountServiceException {
    public ValidationException(String message) {
        super(message);
    }
}
