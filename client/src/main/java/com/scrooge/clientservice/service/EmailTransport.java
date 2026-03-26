package com.scrooge.clientservice.service;

/**
 * Transport abstraction for outbound email delivery.
 *
 * Current implementation is SMTP; future implementations may call
 * a dedicated email service over HTTP/SQS without changing outbox logic.
 */
public interface EmailTransport {
    void send(EmailMessage message);
}
