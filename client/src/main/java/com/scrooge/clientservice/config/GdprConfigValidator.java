package com.scrooge.clientservice.config;

import jakarta.annotation.PostConstruct;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@RequiredArgsConstructor
public class GdprConfigValidator {

    private final GdprProperties gdprProperties;
    private final Environment environment;

    @PostConstruct
    void validate() {
        if (!isProdProfileActive()) {
            return;
        }

        validateRequiredRemoteUrl("client-service.gdpr.account-service-url", gdprProperties.getAccountServiceUrl());
        validateRequiredRemoteUrl("client-service.gdpr.transaction-service-url", gdprProperties.getTransactionServiceUrl());
        validateRequiredRemoteUrl("client-service.gdpr.audit-service-url", gdprProperties.getAuditServiceUrl());
    }

    private boolean isProdProfileActive() {
        for (String profile : environment.getActiveProfiles()) {
            if ("prod".equalsIgnoreCase(profile)) {
                return true;
            }
        }
        return false;
    }

    private static void validateRequiredRemoteUrl(String key, String value) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalStateException("Missing required config for prod profile: " + key);
        }

        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException e) {
            throw new IllegalStateException("Invalid URL for " + key + ": " + value, e);
        }

        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            throw new IllegalStateException("Unsupported URL scheme for " + key + ": " + value);
        }

        String host = uri.getHost();
        if (!StringUtils.hasText(host)) {
            throw new IllegalStateException("URL host is missing for " + key + ": " + value);
        }

        String normalizedHost = host.toLowerCase(Locale.ROOT);
        if ("localhost".equals(normalizedHost) || "127.0.0.1".equals(normalizedHost) || "::1".equals(normalizedHost)) {
            throw new IllegalStateException("Localhost URL is not allowed in prod for " + key + ": " + value);
        }
    }
}

