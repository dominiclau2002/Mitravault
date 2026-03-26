package com.scrooge.clientservice.service;

/**
 * Canonical outbound email contract used by outbox publishers and transports.
 */
public record EmailMessage(
        String recipient,
        String subject,
        String body
) {
}
