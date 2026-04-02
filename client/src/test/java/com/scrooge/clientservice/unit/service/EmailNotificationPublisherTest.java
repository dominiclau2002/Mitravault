package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.clientservice.config.EmailProperties;
import com.scrooge.clientservice.service.EmailNotificationPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import software.amazon.awssdk.services.sqs.SqsClient;

@ExtendWith(MockitoExtension.class)
class EmailNotificationPublisherTest {

    @Mock
    private ObjectProvider<SqsClient> sqsClientProvider;

    @Mock
    private SqsClient sqsClient;

    @Mock
    private ObjectMapper objectMapper;

    private EmailProperties emailProperties;
    private EmailNotificationPublisher publisher;

    @BeforeEach
    void setUp() {
        emailProperties = new EmailProperties();
        publisher = new EmailNotificationPublisher(sqsClientProvider, emailProperties, objectMapper);
    }

    @Test
    void blankQueueUrlIsNoOp() {
        emailProperties.setQueueUrl("");

        publisher.publish("recipient@example.com", "subject", "body");

        verify(sqsClientProvider, never()).getIfAvailable();
    }

    @Test
    void missingSqsClientThrows() {
        emailProperties.setQueueUrl("http://localhost:4566/000000000000/email-notifications");
        when(sqsClientProvider.getIfAvailable()).thenReturn(null);

        assertThrows(IllegalStateException.class,
                () -> publisher.publish("recipient@example.com", "subject", "body"));
    }

    @Test
    void serializationFailureThrows() throws Exception {
        emailProperties.setQueueUrl("http://localhost:4566/000000000000/email-notifications");
        when(sqsClientProvider.getIfAvailable()).thenReturn(sqsClient);
        when(objectMapper.writeValueAsString(any())).thenThrow(new JsonProcessingException("json-fail") {});

        assertThrows(IllegalStateException.class,
                () -> publisher.publish("recipient@example.com", "subject", "body"));
    }

    @Test
    void sqsSendFailureThrows() throws Exception {
        emailProperties.setQueueUrl("http://localhost:4566/000000000000/email-notifications");
        when(sqsClientProvider.getIfAvailable()).thenReturn(sqsClient);
        when(objectMapper.writeValueAsString(any())).thenReturn("{\"to\":\"recipient@example.com\"}");
        org.mockito.Mockito.doThrow(new RuntimeException("queue missing"))
                .when(sqsClient)
                .sendMessage(any(software.amazon.awssdk.services.sqs.model.SendMessageRequest.class));

        assertThrows(IllegalStateException.class,
                () -> publisher.publish("recipient@example.com", "subject", "body"));
    }
}
