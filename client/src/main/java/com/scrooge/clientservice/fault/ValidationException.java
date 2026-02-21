package com.scrooge.clientservice.fault;

public class ValidationException extends ClientServiceException {
    public ValidationException(String message) {
        super(message);
    }
}
