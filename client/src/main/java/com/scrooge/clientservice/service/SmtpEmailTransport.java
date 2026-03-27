package com.scrooge.clientservice.service;

import com.scrooge.clientservice.config.EmailOutboxProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * SMTP-backed transport adapter for outbound email delivery.
 */
@Component
@ConditionalOnProperty(name = "spring.mail.host")
@RequiredArgsConstructor
public class SmtpEmailTransport implements EmailTransport {
    private final JavaMailSender mailSender;
    private final EmailOutboxProperties properties;

    @Override
    public void send(EmailMessage message) {
        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom(properties.getFrom());
        mail.setTo(message.recipient());
        mail.setSubject(message.subject());
        mail.setText(message.body());
        mailSender.send(mail);
    }
}
