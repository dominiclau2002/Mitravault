package com.example.account.exception;

public class NotFoundException extends AccountServiceException {
    public NotFoundException(String message) {
        super(message);
    }
}
