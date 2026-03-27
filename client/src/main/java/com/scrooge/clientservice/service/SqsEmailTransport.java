package com.scrooge.clientservice.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/**
 * SQS-backed transport adapter for outbound email delivery.
 *
 * Active when spring.mail.host is not configured (i.e. production).
 * Delegates to EmailNotificationPublisher which publishes to the SQS
 * email queue consumed by the email-service Lambda.
 */
@Component
@ConditionalOnMissingBean(SmtpEmailTransport.class)
@RequiredArgsConstructor
public class SqsEmailTransport implements EmailTransport {
    private final EmailNotificationPublisher emailNotificationPublisher;

    @Override
    public void send(EmailMessage message) {
        emailNotificationPublisher.publish(message.recipient(), message.subject(), message.body());
    }
}
