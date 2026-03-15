package com.scrooge.clientservice.config;

import java.net.URI;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;

/**
 * Configures AWS SQS client for logging.
 *
 * Supports:
 * - Local development mode (custom endpoint + static credentials): set the endpoint
 * - Production mode (DefaultCredentialsProvider chain): 
 *
 * Bean is created unconditionally because SQS is used by both:
 * - Logs outbox publisher
 * - reassignment inbox poller
 */
@Slf4j
@Configuration
public class SqsConfig {

    @Bean
    public SqsClient sqsClient(LogProperties logProperties) {
        LogProperties.Sqs sqs = logProperties.getSqs();

        // make sure have region
        if (sqs.getRegion() == null || sqs.getRegion().isBlank()) {
            throw new IllegalStateException("SQS region must be configured");
        }

        var builder = SqsClient.builder()
            .region(Region.of(sqs.getRegion()))
            .credentialsProvider(DefaultCredentialsProvider.create());

        // Optional endpoint override if endpoint supplied (for LocalStack only)
        if (sqs.getEndpoint() != null && !sqs.getEndpoint().isBlank()) {
            builder.endpointOverride(URI.create(sqs.getEndpoint()));
        }

        // Log region and endpoint for debugging
        log.info("Initializing SQS client for region {}, endpoint {}", sqs.getRegion(), sqs.getEndpoint());
        return builder.build();
    }
}
