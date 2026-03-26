package com.scrooge.transaction.fraud;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.transaction.model.Transaction;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

import java.net.URI;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Thin wrapper around {@link SqsClient} for the FraudReviewQueue.
 *
 * <p>Behaviour depends on environment variables:
 * <ul>
 *   <li>If {@code SQS_QUEUE_URL} is blank → <b>stub mode</b>: logs the message, no real SQS call.
 *       Used during local development.</li>
 *   <li>If {@code SQS_ENDPOINT} is set → connects to LocalStack (local testing).</li>
 *   <li>Otherwise → connects to real AWS SQS using the default credential chain.</li>
 * </ul>
 *
 * <p>Environment variables:
 * <ul>
 *   <li>{@code SQS_QUEUE_URL}  — full queue URL, e.g. {@code https://sqs.ap-southeast-1.amazonaws.com/123/FraudReviewQueue}
 *       or {@code http://localhost:4566/000000000000/FraudReviewQueue} for LocalStack</li>
 *   <li>{@code SQS_ENDPOINT}   — override endpoint for LocalStack, e.g. {@code http://localhost:4566}</li>
 *   <li>{@code AWS_REGION}     — defaults to {@code ap-southeast-1}</li>
 * </ul>
 */
public class SqsFraudQueue {

    private static final Logger LOG = Logger.getLogger(SqsFraudQueue.class.getName());

    private final SqsClient sqsClient;
    private final String    queueUrl;
    private final boolean   stubMode;
    private final ObjectMapper mapper = new ObjectMapper();

    public SqsFraudQueue() {
        this.queueUrl = env("SQS_QUEUE_FRAUD_NOTIFICATION_URL", "");
        this.stubMode = queueUrl.isBlank();

        if (stubMode) {
            LOG.warning("SQS_QUEUE_URL is not set — running in STUB mode (messages will only be logged)");
            this.sqsClient = null;
        } else {
            this.sqsClient = buildClient();
        }
    }

    /** Package-private constructor for unit tests — inject a mock SqsClient. */
    SqsFraudQueue(SqsClient sqsClient, String queueUrl) {
        this.sqsClient = sqsClient;
        this.queueUrl  = queueUrl;
        this.stubMode  = false;
    }

    /**
     * Sends the flagged transaction to the FraudReviewQueue.
     * The message body is a JSON object: {@code {"transactionId": "...", "riskScore": 66, "signals": "..."}}
     *
     * @return the SQS message ID, or "STUB" in stub mode
     */
    public String enqueue(Transaction transaction, int riskScore, String signals) {
        if (stubMode) {
            LOG.info(() -> String.format(
                    "[STUB] Would enqueue to SQS — txId=%s riskScore=%d signals=%s",
                    transaction.getTransactionId(), riskScore, signals));
            return "STUB";
        }

        try {
            String body = mapper.writeValueAsString(Map.of(
                    "transactionId", transaction.getTransactionId(),
                    "clientId",      transaction.getClientId(),
                    "riskScore",     riskScore,
                    "signals",       signals != null ? signals : ""
            ));

            var result = sqsClient.sendMessage(SendMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .messageBody(body)
                    .build());

            LOG.info(() -> String.format("Enqueued txId=%s to SQS messageId=%s",
                    transaction.getTransactionId(), result.messageId()));
            return result.messageId();

        } catch (Exception ex) {
            LOG.log(Level.SEVERE, ex, () -> "Failed to enqueue txId=" + transaction.getTransactionId());
            return null;
        }
    }

    /**
     * Deletes a message from the queue after the agent resolves the transaction.
     *
     * @param receiptHandle the SQS receipt handle (stored on the transaction record, or passed in)
     */
    public void deleteMessage(String receiptHandle) {
        if (stubMode || receiptHandle == null || receiptHandle.equals("STUB")) {
            LOG.info("[STUB] Would delete SQS message receiptHandle=" + receiptHandle);
            return;
        }

        try {
            sqsClient.deleteMessage(DeleteMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .receiptHandle(receiptHandle)
                    .build());
            LOG.info("Deleted SQS message receiptHandle=" + receiptHandle);
        } catch (Exception ex) {
            LOG.log(Level.WARNING, ex, () -> "Failed to delete SQS message: " + ex.getMessage());
        }
    }

    // ── Client construction ───────────────────────────────────────────────────

    private static SqsClient buildClient() {
        String region   = env("AWS_REGION", "ap-southeast-1");
        String endpoint = env("SQS_ENDPOINT", "");

        var builder = SqsClient.builder().region(Region.of(region));

        if (!endpoint.isBlank()) {
            // LocalStack
            builder.endpointOverride(URI.create(endpoint))
                   .credentialsProvider(StaticCredentialsProvider.create(
                           AwsBasicCredentials.create("local", "local")));
            LOG.info("SqsFraudQueue connecting to LocalStack at " + endpoint);
        } else {
            builder.credentialsProvider(DefaultCredentialsProvider.create());
        }

        return builder.build();
    }

    private static String env(String name, String defaultValue) {
        String v = System.getenv(name);
        return (v != null && !v.isBlank()) ? v : defaultValue;
    }
}
