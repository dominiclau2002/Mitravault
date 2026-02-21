package com.scrooge.clientservice.fault;

public class ForbiddenException extends ClientServiceException {
    public ForbiddenException(String message) {
        super(message);
    }
}
