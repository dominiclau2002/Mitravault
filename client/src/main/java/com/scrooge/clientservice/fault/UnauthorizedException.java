package com.scrooge.clientservice.fault;

public class UnauthorizedException extends ClientServiceException {
    public UnauthorizedException(String message) {
        super(message);
    }
}
