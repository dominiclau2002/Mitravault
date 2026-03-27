package com.scrooge.clientservice.integration.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.clientservice.config.EmailProperties;
import com.scrooge.clientservice.service.EmailNotificationPublisher;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.DeleteQueueRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

class EmailNotificationPublisherLocalStackIntegrationTest {

    private static final String LOCALSTACK_ENDPOINT = "http://localhost:4566";
    private static final Region TEST_REGION = Region.AP_SOUTHEAST_1;

    private String queueUrl;

    @Test
    void publishSendsJsonMessageToSqsQueue() throws Exception {
        try (SqsClient sqsClient = localstackClient()) {
            Assumptions.assumeTrue(isLocalStackReachable(sqsClient), "LocalStack SQS is not reachable — start docker compose first");

            queueUrl = sqsClient.createQueue(CreateQueueRequest.builder()
                    .queueName("email-notif-it-" + UUID.randomUUID())
                    .build())
                .queueUrl();

            EmailProperties props = new EmailProperties();
            props.setQueueUrl(queueUrl);

            ObjectMapper mapper = new ObjectMapper();
            ObjectProvider<SqsClient> provider = new SingletonObjectProvider<>(sqsClient);

            EmailNotificationPublisher publisher = new EmailNotificationPublisher(provider, props, mapper);
            publisher.publish("recipient@example.com", "Test Subject", "Test Body");

            List<Message> messages = sqsClient.receiveMessage(ReceiveMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .maxNumberOfMessages(1)
                    .waitTimeSeconds(5)
                    .build())
                .messages();

            assertEquals(1, messages.size(), "Expected exactly one SQS message");

            JsonNode json = mapper.readTree(messages.get(0).body());
            assertNotNull(json, "Message body should be valid JSON");
            assertEquals("recipient@example.com", json.get("to").asText());
            assertEquals("Test Subject", json.get("subject").asText());
            assertEquals("Test Body", json.get("body").asText());
        }
    }

    @Test
    void publishIsNoOpWhenQueueUrlIsBlank() {
        try (SqsClient sqsClient = localstackClient()) {
            Assumptions.assumeTrue(isLocalStackReachable(sqsClient), "LocalStack SQS is not reachable — start docker compose first");

            EmailProperties props = new EmailProperties();
            props.setQueueUrl(""); // blank — should skip

            ObjectProvider<SqsClient> provider = new SingletonObjectProvider<>(sqsClient);
            EmailNotificationPublisher publisher = new EmailNotificationPublisher(provider, props, new ObjectMapper());

            // Should not throw
            publisher.publish("someone@example.com", "subject", "body");
        }
    }

    @AfterEach
    void cleanupQueue() {
        if (queueUrl == null || queueUrl.isBlank()) {
            return;
        }
        try (SqsClient sqsClient = localstackClient()) {
            sqsClient.deleteQueue(DeleteQueueRequest.builder().queueUrl(queueUrl).build());
        } catch (Exception ignored) {
            // best-effort cleanup
        }
    }

    private static SqsClient localstackClient() {
        return SqsClient.builder()
            .region(TEST_REGION)
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
            .endpointOverride(URI.create(LOCALSTACK_ENDPOINT))
            .build();
    }

    private static boolean isLocalStackReachable(SqsClient sqsClient) {
        try {
            sqsClient.listQueues();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Minimal ObjectProvider that returns a fixed instance. */
    private record SingletonObjectProvider<T>(T instance) implements ObjectProvider<T> {
        @Override
        public T getObject() { return instance; }

        @Override
        public T getObject(Object... args) { return instance; }

        @Override
        public T getIfAvailable() { return instance; }

        @Override
        public T getIfUnique() { return instance; }
    }
}
