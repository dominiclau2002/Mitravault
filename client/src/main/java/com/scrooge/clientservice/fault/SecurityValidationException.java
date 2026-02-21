package com.scrooge.clientservice.fault;

public class SecurityValidationException extends ClientServiceException {
    public SecurityValidationException(String message) {
        super(message);
    }
}
