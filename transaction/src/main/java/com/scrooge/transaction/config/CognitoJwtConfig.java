package com.scrooge.transaction.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collection;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.StringUtils;

@Slf4j
@Configuration
public class CognitoJwtConfig {

    @Bean
    public JwtDecoder jwtDecoder(SecurityProperties securityProperties) {
        SecurityProperties.Cognito cognito = securityProperties.getCognito();

        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(cognito.getJwksUri()).build();
        OAuth2TokenValidator<Jwt> withIssuer = JwtValidators.createDefaultWithIssuer(cognito.getIssuerUri());
        OAuth2TokenValidator<Jwt> withAudience = audienceValidator(cognito.getAudience());
        decoder.setJwtValidator(token -> {
            OAuth2TokenValidatorResult issuerResult = withIssuer.validate(token);
            return issuerResult.hasErrors() ? issuerResult : withAudience.validate(token);
        });
        return decoder;
    }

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
                    log.info("Cognito JWKS OK: status={}, keys~{} | issuer={}", response.statusCode(),
                            keyCount > 0 ? keyCount : "?", securityProperties.getCognito().getIssuerUri());
                } else {
                    String body = response.body() == null ? "" : response.body();
                    log.warn("Cognito JWKS unexpected response: status={} body={}", response.statusCode(),
                            body.length() > 200 ? body.substring(0, 200) + "..." : body);
                }
            } catch (Exception ex) {
                log.error("Cognito JWKS connection FAILED: {} | uri={} | cause={}", ex.getMessage(), jwksUri,
                        ex.getCause() != null ? ex.getCause().getMessage() : "none");
            }
        };
    }

    private static OAuth2TokenValidator<Jwt> audienceValidator(String audience) {
        return jwt -> {
            if (!StringUtils.hasText(audience)) {
                return OAuth2TokenValidatorResult.success();
            }

            Object aud = jwt.getClaims().get("aud");
            if (aud instanceof String audValue && Objects.equals(audValue, audience)) {
                return OAuth2TokenValidatorResult.success();
            }
            if (aud instanceof Collection<?> values && values.contains(audience)) {
                return OAuth2TokenValidatorResult.success();
            }

            // Cognito access tokens usually expose app client id as client_id, not aud.
            Object clientId = jwt.getClaims().get("client_id");
            if (clientId instanceof String clientIdValue && Objects.equals(clientIdValue, audience)) {
                return OAuth2TokenValidatorResult.success();
            }

            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid audience", null));
        };
    }
}
