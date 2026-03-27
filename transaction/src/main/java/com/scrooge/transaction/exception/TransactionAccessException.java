package com.scrooge.transaction.exception;

import org.springframework.http.HttpStatus;

public class TransactionAccessException extends RuntimeException {

    private final HttpStatus status;

    public TransactionAccessException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
