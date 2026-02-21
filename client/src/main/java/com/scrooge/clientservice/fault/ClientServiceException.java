package com.scrooge.clientservice.fault;

public abstract class ClientServiceException extends RuntimeException {
    protected ClientServiceException(String message) {
        super(message);
    }
}
