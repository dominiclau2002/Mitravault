package com.scrooge.clientservice.integration.service;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.clientservice.config.ReassignmentProperties;
import com.scrooge.clientservice.entity.ClientReassignmentInboxEntity;
import com.scrooge.clientservice.repository.ClientReassignmentInboxRepository;
import com.scrooge.clientservice.service.ReassignmentInboxPoller;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.DeleteQueueRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

class ReassignmentInboxPollerLocalStackIntegrationTest {

    private static final String LOCALSTACK_ENDPOINT = "http://localhost:4566";
    private static final Region TEST_REGION = Region.AP_SOUTHEAST_1;

    private String queueUrl;

    @Test
    void singlePollTickIngestsAtMostConfiguredMaxMessages() {
        try (SqsClient sqsClient = localstackClient()) {
            Assumptions.assumeTrue(isLocalStackReachable(sqsClient), "LocalStack SQS is not reachable");

            queueUrl = sqsClient.createQueue(CreateQueueRequest.builder()
                    .queueName("reassignment-poller-it-" + UUID.randomUUID())
                    .build())
                .queueUrl();

            int totalMessages = 7;
            for (int i = 1; i <= totalMessages; i++) {
                sqsClient.sendMessage(SendMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .messageBody(validEventJson(i))
                        .build());
            }

            waitForVisibleMessages(sqsClient, queueUrl, totalMessages, Duration.ofSeconds(5));

            ReassignmentProperties properties = new ReassignmentProperties();
            properties.setQueueUrl(queueUrl);
            properties.setMaxMessages(5);

            ClientReassignmentInboxRepository inboxRepository = mock(ClientReassignmentInboxRepository.class);
            AtomicInteger persistedCount = new AtomicInteger(0);
            when(inboxRepository.save(any(ClientReassignmentInboxEntity.class)))
                .thenAnswer(invocation -> {
                    persistedCount.incrementAndGet();
                    return invocation.getArgument(0);
                });

            ReassignmentInboxPoller poller = new ReassignmentInboxPoller(
                    sqsClient, new ObjectMapper(), properties, inboxRepository);

            poller.poll();

            assertTrue(
                persistedCount.get() <= 5,
                "A single poll tick must ingest at most maxMessages=5");
            assertTrue(
                persistedCount.get() > 0,
                "Expected at least one message to be ingested when queue has messages");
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
            // best-effort cleanup for ephemeral test queues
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

    private static void waitForVisibleMessages(
            SqsClient sqsClient, String queueUrl, int expectedAtLeast, Duration timeout) {
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            int visible = Integer.parseInt(sqsClient.getQueueAttributes(GetQueueAttributesRequest.builder()
                    .queueUrl(queueUrl)
                    .attributeNames(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES)
                    .build())
                .attributes()
                .getOrDefault(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES, "0"));
            if (visible >= expectedAtLeast) {
                return;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static String validEventJson(int index) {
        return """
            {
              "eventId":"evt-it-%d",
              "disabledAgentId":"agent-disabled",
              "replacementAgentIds":["agent-A","agent-B"],
              "changedBy":"admin-1",
              "changeReason":"agent_disabled"
            }
            """.formatted(index);
    }
}
