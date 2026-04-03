package com.scrooge.transaction.outbox;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ScanRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Scheduled Lambda — drains the {@code transaction_outbox} DynamoDB table.
 *
 * <p>Triggered by an EventBridge schedule (e.g. every minute). For each
 * {@code PENDING} entry it:
 * <ol>
 *   <li>Publishes the {@code payload} JSON to the SQS logging queue.</li>
 *   <li>Marks the entry {@code PROCESSED}.</li>
 * </ol>
 *
 * <p>If the SQS publish fails it increments {@code attempts} and leaves
 * the entry {@code PENDING} for the next invocation. Entries that reach
 * {@value #MAX_ATTEMPTS} attempts are skipped (dead-letter by convention).
 *
 * <p>Stub mode: when {@code SQS_QUEUE_LOGGING_URL} is blank (local dev),
 * payloads are logged instead of published and the entry is still marked
 * {@code PROCESSED} so the table does not accumulate stale rows.
 *
 * <p>Environment variables:
 * <ul>
 *   <li>{@code DYNAMODB_OUTBOX_TABLE_NAME} — defaults to {@code transaction_outbox}</li>
 *   <li>{@code SQS_QUEUE_LOGGING_URL}       — full SQS queue URL for the logging queue</li>
 *   <li>{@code SQS_ENDPOINT}                — LocalStack override</li>
 *   <li>{@code DYNAMODB_ENDPOINT}           — LocalStack DynamoDB override</li>
 *   <li>{@code DYNAMODB_PORT}               — port suffix appended to endpoint</li>
 *   <li>{@code AWS_REGION}                  — defaults to {@code ap-southeast-1}</li>
 * </ul>
 */
public class OutboxPollerHandler implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    private static final Logger LOG = Logger.getLogger(OutboxPollerHandler.class.getName());

    private static final String STATUS_PENDING   = "PENDING";
    private static final String STATUS_PROCESSED = "PROCESSED";
    private static final int    MAX_ITEMS_PER_POLL = 50;
    private static final int    MAX_ATTEMPTS       = 5;

    private final DynamoDbClient dynamoDbClient;
    private final SqsClient      sqsClient;
    private final String         outboxTableName;
    private final String         loggingQueueUrl;
    private final boolean        stubMode;

    public OutboxPollerHandler() {
        this.outboxTableName  = env("DYNAMODB_OUTBOX_TABLE_NAME", "transaction_outbox");
        this.loggingQueueUrl  = env("SQS_QUEUE_LOGGING_URL", "");
        this.stubMode         = loggingQueueUrl.isBlank();

        String region      = env("AWS_REGION", "ap-southeast-1");
        String ddbEndpoint = env("DYNAMODB_ENDPOINT", "");
        String ddbPort     = env("DYNAMODB_PORT", "");
        String sqsEndpoint = env("SQS_ENDPOINT", "");
        String accessKey   = env("AWS_ACCESS_KEY_ID", "local");
        String secretKey   = env("AWS_SECRET_ACCESS_KEY", "local");

        // ── DynamoDB client ───────────────────────────────────────────────────
        var ddbBuilder = DynamoDbClient.builder().region(Region.of(region));
        if (!ddbEndpoint.isBlank()) {
            String fullEndpoint = ddbPort.isBlank() ? ddbEndpoint : ddbEndpoint + ":" + ddbPort;
            ddbBuilder.endpointOverride(URI.create(fullEndpoint))
                    .credentialsProvider(StaticCredentialsProvider.create(
                            AwsBasicCredentials.create(accessKey, secretKey)));
        } else {
            ddbBuilder.credentialsProvider(DefaultCredentialsProvider.create());
        }
        this.dynamoDbClient = ddbBuilder.build();

        // ── SQS client (skipped in stub mode) ────────────────────────────────
        if (stubMode) {
            LOG.warning("SQS_QUEUE_LOGGING_URL not set — OutboxPoller running in STUB mode");
            this.sqsClient = null;
        } else {
            var sqsBuilder = SqsClient.builder().region(Region.of(region));
            if (!sqsEndpoint.isBlank()) {
                sqsBuilder.endpointOverride(URI.create(sqsEndpoint))
                        .credentialsProvider(StaticCredentialsProvider.create(
                                AwsBasicCredentials.create(accessKey, secretKey)));
            } else {
                sqsBuilder.credentialsProvider(DefaultCredentialsProvider.create());
            }
            this.sqsClient = sqsBuilder.build();
        }
    }

    @Override
    public Map<String, Object> handleRequest(Map<String, Object> event, Context context) {
        LOG.info("OutboxPoller starting — table=" + outboxTableName);

        List<Map<String, AttributeValue>> pending = scanPending();
        LOG.info(() -> "Found " + pending.size() + " pending outbox entries");

        int processed = 0;
        int failed    = 0;

        for (Map<String, AttributeValue> item : pending) {
            String outboxId  = item.get("outbox_id").s();
            String createdAt = item.get("created_at").s();
            String payload   = item.get("payload").s();

            try {
                if (stubMode) {
                    LOG.info("[STUB] Would publish outbox entry outboxId=" + outboxId + " payload=" + payload);
                } else {
                    sqsClient.sendMessage(SendMessageRequest.builder()
                            .queueUrl(loggingQueueUrl)
                            .messageBody(payload)
                            .build());
                    LOG.info(() -> "Published outboxId=" + outboxId + " to logging queue");
                }
                markProcessed(outboxId, createdAt);
                processed++;

            } catch (Exception e) {
                LOG.log(Level.WARNING, "Failed to publish outboxId=" + outboxId + ": " + e.getMessage(), e);
                incrementAttempts(outboxId, createdAt);
                failed++;
            }
        }

        LOG.info("OutboxPoller done — processed=" + processed + " failed=" + failed);
        return Map.of("processed", processed, "failed", failed);
    }

    // ── DynamoDB helpers ──────────────────────────────────────────────────────

    private List<Map<String, AttributeValue>> scanPending() {
        var response = dynamoDbClient.scan(ScanRequest.builder()
                .tableName(outboxTableName)
                .filterExpression("#s = :pending AND attempts < :maxAttempts")
                .expressionAttributeNames(Map.of("#s", "status"))
                .expressionAttributeValues(Map.of(
                        ":pending",     AttributeValue.fromS(STATUS_PENDING),
                        ":maxAttempts", AttributeValue.fromN(String.valueOf(MAX_ATTEMPTS))
                ))
                .limit(MAX_ITEMS_PER_POLL)
                .build());
        return response.items();
    }

    private void markProcessed(String outboxId, String createdAt) {
        dynamoDbClient.updateItem(UpdateItemRequest.builder()
                .tableName(outboxTableName)
                .key(Map.of(
                        "outbox_id",  AttributeValue.fromS(outboxId),
                        "created_at", AttributeValue.fromS(createdAt)
                ))
                .updateExpression("SET #s = :processed, attempts = attempts + :one")
                .expressionAttributeNames(Map.of("#s", "status"))
                .expressionAttributeValues(Map.of(
                        ":processed", AttributeValue.fromS(STATUS_PROCESSED),
                        ":one",       AttributeValue.fromN("1")
                ))
                .build());
    }

    private void incrementAttempts(String outboxId, String createdAt) {
        dynamoDbClient.updateItem(UpdateItemRequest.builder()
                .tableName(outboxTableName)
                .key(Map.of(
                        "outbox_id",  AttributeValue.fromS(outboxId),
                        "created_at", AttributeValue.fromS(createdAt)
                ))
                .updateExpression("SET attempts = attempts + :one")
                .expressionAttributeValues(Map.of(
                        ":one", AttributeValue.fromN("1")
                ))
                .build());
    }

    private static String env(String name, String defaultValue) {
        String v = System.getenv(name);
        return (v != null && !v.isBlank()) ? v : defaultValue;
    }
}
