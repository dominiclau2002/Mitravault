package com.scrooge.clientservice.config;

import com.scrooge.clientservice.security.CognitoJwtValidator;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Provides CognitoJwtValidator and JwtDecoder beans.
 * CognitoJwtValidator is used by SOAP auth; JwtDecoder is required by OAuth2 resource server (HttpSecurityConfig).
 */
@Slf4j
@Configuration
public class CognitoJwtValidatorConfig {

    @Bean
    public CognitoJwtValidator cognitoJwtValidator(SecurityProperties securityProperties) {
        return new CognitoJwtValidator(securityProperties);
    }

    /**
     * JWT decoder for OAuth2 resource server; uses Cognito JWKS from configuration.
     */
    @Bean
    public JwtDecoder jwtDecoder(SecurityProperties securityProperties) {
        String jwksUri = securityProperties.getCognito().getJwksUri();
        return NimbusJwtDecoder.withJwkSetUri(jwksUri).build();
    }

    /**
     * At startup, probes the Cognito JWKS endpoint to verify connectivity.
     * Logs success (key count) or failure (exception) to help debug "Invalid signature" issues.
     */
    @Bean
    public ApplicationRunner cognitoJwksConnectionCheck(SecurityProperties securityProperties) {
        return args -> {
            String jwksUri = securityProperties.getCognito().getJwksUri();
            log.info("Cognito JWKS connection check: fetching {}", jwksUri);
            try {
                HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(jwksUri))
                        .timeout(Duration.ofSeconds(5))
                        .GET()
                        .build();
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    String body = response.body();
                    int keyCount = body.contains("\"keys\"") ? (body.split("\"kid\"", -1).length - 1) : 0;
                    log.info("Cognito JWKS OK: status={}, keys≈{} | issuer={}", response.statusCode(),
                            keyCount > 0 ? keyCount : "?", securityProperties.getCognito().getIssuerUri());
                } else {
                    log.warn("Cognito JWKS unexpected response: status={} body={}", response.statusCode(),
                            response.body().length() > 200 ? response.body().substring(0, 200) + "..." : response.body());
                }
            } catch (Exception ex) {
                log.error("Cognito JWKS connection FAILED: {} | uri={} | cause={}", ex.getMessage(), jwksUri,
                        ex.getCause() != null ? ex.getCause().getMessage() : "none");
            }
        };
    }
}
