package com.example.account.exception;

public class UnauthorizedException extends AccountServiceException {
    public UnauthorizedException(String message) {
        super(message);
    }
}
