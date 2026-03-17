package com.scrooge.clientservice.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for reassignment inbox ingestion and processing.
 *
 * Binds queue polling, DB processor, retry/backoff, and cleanup retention settings.
 */
@Data
@ConfigurationProperties(prefix = "client-service.reassignment.inbox")
public class ReassignmentProperties {
    /** Queue URL for disabled-agent reassignment events from User Service. */
    private String queueUrl = "";
    /** Poll interval for inbox queue reads. */
    private long intervalMs = 1000;
    /** Max SQS messages to pull per poll tick (SQS max is 10). */
    private int maxMessages = 10;
    /** Max DB rows to process per processor tick. */
    private int processorBatchSize = 100;
    /** Processor interval for running business reassignment from inbox rows. */
    private long processorIntervalMs = 1000;
    private int maxRetries = 8;
    private long backoffBaseMs = 500;
    private long backoffMaxMs = 60000;
    private double backoffJitterRatio = 0.2;
    /** Interval for periodic cleanup of processed inbox rows. */
    private long cleanupIntervalMs = 3600000;
    /** Retention window for processed rows before deletion. */
    private int processedRetentionDays = 30;
}
