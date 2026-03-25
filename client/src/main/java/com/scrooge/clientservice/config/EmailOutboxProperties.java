package com.scrooge.clientservice.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "client-service.email.outbox")
public class EmailOutboxProperties {
    private int batchSize = 200;
    private long intervalMs = 1000;
    private int maxRetries = 8;
    private long backoffBaseMs = 500;
    private long backoffMaxMs = 60000;
    private double backoffJitterRatio = 0.2;
    private String from = "noreply@scroogebank.com";
}
