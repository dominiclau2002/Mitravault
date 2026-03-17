package com.scrooge.clientservice.service;

import java.time.Instant;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.clientservice.config.ReassignmentProperties;
import com.scrooge.clientservice.entity.ClientReassignmentInboxEntity;
import com.scrooge.clientservice.entity.ReassignmentInboxStatus;
import com.scrooge.clientservice.repository.ClientReassignmentInboxRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

/**
 * Polls reassignment events from SQS and stores them in the local inbox table.
 *
 * This is the ingestion stage of the inbox pattern: persist first, then acknowledge SQS.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReassignmentInboxPoller {
    private final SqsClient sqsClient;
    private final ObjectMapper objectMapper;
    private final ReassignmentProperties properties;
    private final ClientReassignmentInboxRepository inboxRepository;

    @Scheduled(fixedDelayString = "${client-service.reassignment.inbox.interval-ms:1000}")
    public void poll() {
        String queueUrl = properties.getQueueUrl();
        if (queueUrl == null || queueUrl.isBlank()) {
            return;
        }

        int maxMessages = Math.min(10, Math.max(1, properties.getMaxMessages()));
        var response = sqsClient.receiveMessage(ReceiveMessageRequest.builder()
                .queueUrl(queueUrl)
                .maxNumberOfMessages(maxMessages)
                .waitTimeSeconds(1)
                .messageSystemAttributeNames(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT)
                .build());

        for (var msg : response.messages()) {
            try {
                AgentDisabledReassignmentEvent event =
                        objectMapper.readValue(msg.body(), AgentDisabledReassignmentEvent.class);
                if (event.eventId() == null || event.eventId().isBlank()) {
                    throw new IllegalArgumentException("eventId is required");
                }
                // save msg to postgresql before deleting from sqs
                persistInboxEvent(event.eventId().trim(), msg.body());

                sqsClient.deleteMessage(DeleteMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .receiptHandle(msg.receiptHandle())
                        .build());
                log.debug("Reassignment message ingested: messageId={} eventId={}", msg.messageId(), event.eventId());
            } catch (JsonProcessingException | IllegalArgumentException e) {
                // Leave on queue; SQS redrive policy will retry and eventually move to DLQ.
                String receiveCount = msg.attributes().get(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT);
                log.warn("Invalid reassignment message left for retry/DLQ: messageId={} receiveCount={} error={}",
                        msg.messageId(), receiveCount, e.getMessage());
            } catch (DataIntegrityViolationException duplicate) {
                // Duplicate event id is already persisted; ack queue message.
                sqsClient.deleteMessage(DeleteMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .receiptHandle(msg.receiptHandle())
                        .build());
                log.info("Duplicate reassignment inbox event ignored and acked: messageId={}", msg.messageId());
            } catch (Exception e) {
                // Transient processing/storage failure. Message remains on queue for retry.
                String receiveCount = msg.attributes().get(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT);
                log.error("Failed to ingest reassignment message (will retry): messageId={} receiveCount={} error={}",
                        msg.messageId(), receiveCount, e.getMessage(), e);
            }
        }
    }

    private void persistInboxEvent(String eventId, String body) {
        ClientReassignmentInboxEntity row = new ClientReassignmentInboxEntity();
        row.setEventId(eventId);
        row.setMessageBody(body);
        row.setStatus(ReassignmentInboxStatus.PENDING);
        row.setRetryCount(0);
        row.setNextAttemptAt(Instant.now());
        row.setLastError(null);
        row.setProcessedAt(null);
        row.setReassignedCount(0);
        inboxRepository.save(row);
    }
}
