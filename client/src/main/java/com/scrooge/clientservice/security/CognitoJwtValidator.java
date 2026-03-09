package com.scrooge.clientservice.security;

import com.scrooge.clientservice.config.SecurityProperties;
import com.scrooge.clientservice.fault.UnauthorizedException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collection;
import java.util.concurrent.Callable;
import java.util.EnumSet;
import java.util.Objects;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.cache.Cache;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Authentication adapter between Cognito and the internal domain model.
 * Validates JWT tokens and extracts the RequestActor.
 * Instantiated via SecurityConfig @Bean to avoid constructor resolution issues.
 */
public class CognitoJwtValidator {
    private static final Logger log = LoggerFactory.getLogger(CognitoJwtValidator.class);
    private final JwtDecoder jwtDecoder;
    private final String expectedAudience;
    private final String expectedIssuer;
    private final String jwksUri;

    public CognitoJwtValidator(SecurityProperties securityProperties) {
        SecurityProperties.Cognito cognito = securityProperties.getCognito();
        this.jwksUri = cognito.getJwksUri();
        this.expectedIssuer = cognito.getIssuerUri();
        log.info("CognitoJwtValidator using JWKS: {} | issuer: {}", jwksUri, expectedIssuer);
        // Use no-op cache in dev so each request fetches fresh JWKS (avoids stale cache after key changes)
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwksUri)
                .cache(noOpJwksCache())
                .build();
        OAuth2TokenValidator<Jwt> withIssuer = JwtValidators.createDefaultWithIssuer(expectedIssuer);
        OAuth2TokenValidator<Jwt> withAudience = audienceValidator(cognito.getAudience());
        decoder.setJwtValidator(token -> withIssuer.validate(token).hasErrors()
                ? withIssuer.validate(token)
                : withAudience.validate(token));
        this.jwtDecoder = decoder;
        this.expectedAudience = cognito.getAudience();
    }

    // secondary constructor for testing purposes
    public CognitoJwtValidator(JwtDecoder jwtDecoder, String expectedAudience) {
        this.jwtDecoder = jwtDecoder;
        this.expectedAudience = expectedAudience;
        this.expectedIssuer = null;
        this.jwksUri = null;
    }

    /**
     * Validates JWT token and converts it into internal RequestActor.
     * Throws UnauthorizedException if token is invalid, expired,
     * improperly signed, or missing required claims.
     */
    public RequestActor validateAndBuildActor(String token) {
        String tokenKid = parseKidFromHeader(token);
        log.info("[CHECKPOINT 3] CognitoJwtValidator.decode: jwksUri={}, tokenKid={}, tokenLength={}",
                jwksUri, tokenKid, token != null ? token.length() : 0);
        try {
            Jwt jwt = jwtDecoder.decode(token);
            if (jwt == null) {
                throw new UnauthorizedException("JWT decode returned null");
            }
            if (log.isDebugEnabled()) {
                log.debug("[CHECKPOINT 4] CognitoJwtValidator: decode succeeded, sub={}", jwt.getSubject());
            }
            if (audienceValidator(expectedAudience).validate(jwt).hasErrors()) {
                throw new UnauthorizedException("Invalid token audience");
            }
            // extract subject from the jwt claims
            String subject = jwt.getSubject();
            if (subject == null || subject.isBlank()) {
                throw new UnauthorizedException("Missing subject claim");
            }

            // extract roles from the jwt claims
            EnumSet<UserRole> roles = extractRoles(jwt);

            if (roles.isEmpty()) {
                throw new UnauthorizedException("Missing role claims");
            }
            return new RequestActor(subject, roles);
        } catch (RuntimeException ex) {
            String truncated = token != null && token.length() > 20
                    ? token.substring(0, 10) + "..." + token.substring(token.length() - 10)
                    : "(token null or too short)";
            Throwable cause = ex.getCause();
            String causeMsg = cause != null ? cause.getMessage() : null;
            String tokenIss = parseIssFromToken(token);
            log.warn("[CHECKPOINT 5] JWT validation FAILED: {} | cause: {} | tokenKid: {} | jwksUri: {} | token: {}",
                    ex.getMessage(), causeMsg, tokenKid, jwksUri, truncated);
            if (ex.getMessage() != null && ex.getMessage().contains("iss")) {
                log.warn("[CHECKPOINT 5] Issuer mismatch: token.iss={} | expected={}", tokenIss, expectedIssuer);
            }
            if (jwksUri != null) {
                logJwksOnFailure();
            }
            if (log.isDebugEnabled() && cause != null) {
                log.debug("JWT validation exception chain", ex);
            }
            throw new UnauthorizedException("Invalid or expired JWT token");
        }
    }



    private EnumSet<UserRole> extractRoles(Jwt jwt) {
        EnumSet<UserRole> roles = EnumSet.noneOf(UserRole.class);
        Object groups = jwt.getClaims().get("cognito:groups");
    
        if (groups instanceof Collection<?> values) {
            for (Object value : values) {
                addRole(roles, value);
            }
        } else if (groups instanceof String text) {
            for (String rawRole : text.split(",")) {
                addRole(roles, rawRole);
            }
        }
    
        return roles;
    }
    
    private void addRole(EnumSet<UserRole> roles, Object value) {
        if (value != null) {
            roles.add(UserRole.fromGroup(String.valueOf(value)));
        }
    }

    /** No-op cache so JWKS is fetched on every decode; avoids stale keys after cognito restart. */
    private static Cache noOpJwksCache() {
        return new Cache() {
            @Override
            @NonNull
            public String getName() {
                return "jwk-no-cache";
            }

            @Override
            @NonNull
            public Object getNativeCache() {
                return this;
            }

            @Override
            @Nullable
            public Cache.ValueWrapper get(@NonNull Object key) {
                return null;
            }

            @Override
            @Nullable
            public <T> T get(@NonNull Object key, @Nullable Class<T> type) {
                return null;
            }

            @Override
            public <T> T get(@NonNull Object key, @NonNull Callable<T> valueLoader) {
                try {
                    return valueLoader.call();
                } catch (Exception e) {
                    throw new org.springframework.cache.Cache.ValueRetrievalException(key, valueLoader, e);
                }
            }

            @Override
            public void put(@NonNull Object key, @Nullable Object value) {
                // no-op: never store
            }

            @Override
            public void evict(@NonNull Object key) {
            }

            @Override
            public void clear() {
            }
        };
    }

    /** Parses iss claim from JWT payload (unverified) for diagnostic logging. */
    private static String parseIssFromToken(String token) {
        if (token == null || !token.contains(".")) {
            return "(parse failed)";
        }
        try {
            int dot = token.indexOf('.');
            int dot2 = token.indexOf('.', dot + 1);
            if (dot2 <= dot) {
                return "(no payload)";
            }
            String payloadB64 = token.substring(dot + 1, dot2);
            String payloadJson = new String(Base64.getUrlDecoder().decode(payloadB64), StandardCharsets.UTF_8);
            int idx = payloadJson.indexOf("\"iss\"");
            if (idx < 0) {
                return "(no iss)";
            }
            int start = payloadJson.indexOf("\"", idx + 5) + 1;
            int end = payloadJson.indexOf("\"", start);
            return start > 0 && end > start ? payloadJson.substring(start, end) : "(parse failed)";
        } catch (Exception e) {
            return "(err: " + e.getMessage() + ")";
        }
    }

    /** Decodes JWT header (unverified) to extract kid for debugging. */
    private static String parseKidFromHeader(String token) {
        if (token == null || !token.contains(".")) {
            return "?";
        }
        try {
            String headerB64 = token.substring(0, token.indexOf('.'));
            String headerJson = new String(Base64.getUrlDecoder().decode(headerB64), StandardCharsets.UTF_8);
            int idx = headerJson.indexOf("\"kid\"");
            if (idx < 0) {
                return "(no kid)";
            }
            int start = headerJson.indexOf("\"", idx + 5) + 1;
            int end = headerJson.indexOf("\"", start);
            return start > 0 && end > start ? headerJson.substring(start, end) : "?";
        } catch (Exception e) {
            return "parseErr:" + e.getMessage();
        }
    }

    /** Fetches and logs current JWKS keys on validation failure (DEBUG only). */
    private void logJwksOnFailure() {
        try {
            java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
                    .connectTimeout(java.time.Duration.ofSeconds(3)).build();
            java.net.http.HttpRequest req = java.net.http.HttpRequest.newBuilder()
                    .uri(java.net.URI.create(jwksUri))
                    .timeout(java.time.Duration.ofSeconds(3))
                    .GET().build();
            java.net.http.HttpResponse<String> res = client.send(req, java.net.http.HttpResponse.BodyHandlers.ofString());
            String body = res.body();
            if (body != null && body.contains("\"kid\"")) {
                log.info("[CHECKPOINT 6] JWKS at failure (for comparison): {} ... keys/kid in response",
                        body.length() > 400 ? body.substring(0, 400) + "..." : body);
            }
        } catch (Exception e) {
            log.warn("[CHECKPOINT 6] Could not fetch JWKS for comparison: {}", e.getMessage());
        }
    }

    /**
     * Validates that JWT audience claim matches expected audience.
     * Supports both single string and array audiences.
     */
    private static OAuth2TokenValidator<Jwt> audienceValidator(String audience) {
            return jwt -> {
                Object aud = jwt.getClaims().get("aud");
                if (aud instanceof String audValue && Objects.equals(audValue, audience)) {
                    return OAuth2TokenValidatorResult.success();
                }
                if (aud instanceof Collection<?> values && values.contains(audience)) {
                    return OAuth2TokenValidatorResult.success();
                }
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid audience", null));
            };
        }
    
}
