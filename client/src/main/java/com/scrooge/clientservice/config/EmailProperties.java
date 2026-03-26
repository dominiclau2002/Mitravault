package com.scrooge.clientservice.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for the shared email notification queue.
 *
 * Binds the SQS queue URL used to publish email events to the email-service Lambda.
 * When queue-url is empty, email publishing is disabled (no-op).
 */
@Data
@ConfigurationProperties(prefix = "client-service.email")
public class EmailProperties {
    /** SQS queue URL for email notification events. When empty, publishing is skipped. */
    private String queueUrl = "";
}
