package com.scrooge.clientservice.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "client-service.gdpr.erasure")
public class GdprErasureProperties {
    private int batchSize = 25;
    private long intervalMs = 1000;
    private int maxRetries = 8;
    private long backoffBaseMs = 500;
    private long backoffMaxMs = 60000;
    private double backoffJitterRatio = 0.2;
}
