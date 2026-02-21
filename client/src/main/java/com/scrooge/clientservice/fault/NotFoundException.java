package com.scrooge.clientservice.fault;

public class NotFoundException extends ClientServiceException {
    public NotFoundException(String message) {
        super(message);
    }
}
