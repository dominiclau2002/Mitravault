package com.scrooge.clientservice.service;

import com.scrooge.clientservice.entity.EmailOutboxEntity;
import com.scrooge.clientservice.repository.EmailOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class EmailOutboxService {
    private final EmailOutboxRepository emailOutboxRepository;

    @Transactional
    public void enqueueClientLifecycleEmail(Long clientId, String recipient, String subject, String body) {
        if (recipient == null || recipient.isBlank()) {
            return;
        }
        emailOutboxRepository.save(new EmailOutboxEntity(clientId, recipient, subject, body));
    }
}
