package com.scrooge.clientservice.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;


/**
 * Configuration properties for application logging.
 *
 * Defines SQS destination and outbox batching behavior.
 * AWS credentials are resolved via DefaultCredentialsProvider
 * and must not be stored in configuration files.
 */
@Data
@ConfigurationProperties(prefix = "client-service.log")
public class LogProperties {
    private Sqs sqs = new Sqs();
    private Outbox outbox = new Outbox();

    @Data
    public static class Outbox {
        private int batchSize = 200;
        private long intervalMs = 1000;
        private int maxRetries = 8;
        private long backoffBaseMs = 500;
        private long backoffMaxMs = 60000;
        private double backoffJitterRatio = 0.2;
    }

    /**
     * SQS configuration for log publishing.
     * Credentials are not configured here and must be supplied
     * via environment variables or IAM roles.
     */
    @Data
    public static class Sqs {
        /** SQS queue URL. When empty, logging is disabled (no-op). */
        private String queueUrl = "";
        /** Optional SQS DLQ URL for permanently failed messages. */
        private String dlqQueueUrl = "";
        private String region = "ap-southeast-1";
        /** Endpoint override for LocalStack or custom SQS endpoint. */
        private String endpoint = "";
    }
}
