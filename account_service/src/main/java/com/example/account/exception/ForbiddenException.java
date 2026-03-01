package com.example.account.exception;

public class ForbiddenException extends AccountServiceException {
    public ForbiddenException(String message) {
        super(message);
    }
}
