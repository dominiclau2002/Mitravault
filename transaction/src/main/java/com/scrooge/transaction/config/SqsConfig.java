package com.scrooge.transaction.config;

import com.scrooge.transaction.fraud.SqsFraudQueue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers {@link SqsFraudQueue} as a Spring bean so it can be injected
 * into {@code FraudReviewService} and other Spring-managed components.
 *
 * <p>SqsFraudQueue reads its own config from environment variables
 * (SQS_QUEUE_URL, SQS_ENDPOINT), so no additional properties are needed here.
 */
@Configuration
public class SqsConfig {

    @Bean
    public SqsFraudQueue sqsFraudQueue() {
        return new SqsFraudQueue();
    }
}
