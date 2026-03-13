package com.scrooge.clientservice.integration.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.scrooge.clientservice.config.SecurityProperties;
import com.scrooge.clientservice.security.CognitoJwtValidator;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.UserRole;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CognitoJwtValidatorJwksCacheIntegrationTest {

    @Test
    void jwksIsFetchedOnceWithinTtlAndRefetchedAfterExpiry() throws Exception {
        RSAKey rsaKey = generateRsaJwk("kid-1");
        String jwksJson = new JWKSet(rsaKey.toPublicJWK()).toString();
        AtomicInteger jwksFetchCount = new AtomicInteger(0);

        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/.well-known/jwks.json", exchange -> {
            jwksFetchCount.incrementAndGet();
            writeJson(exchange, 200, jwksJson);
        });
        server.start();

        try {
            int port = server.getAddress().getPort();
            String issuer = "http://localhost:" + port;
            String jwksUri = issuer + "/.well-known/jwks.json";

            SecurityProperties props = new SecurityProperties();
            props.getCognito().setIssuerUri(issuer);
            props.getCognito().setAudience("client-service");
            props.getCognito().setJwksUri(jwksUri);
            props.getCognito().setJwksCacheTtl(Duration.ofMillis(200));

            CognitoJwtValidator validator = new CognitoJwtValidator(props);
            String token = signedToken(rsaKey, issuer, "client-service", "agent-1");

            RequestActor first = validator.validateAndBuildActor(token);
            RequestActor second = validator.validateAndBuildActor(token);

            assertEquals("agent-1", first.subject());
            assertEquals("agent-1", second.subject());
            assertTrue(first.roles().contains(UserRole.AGENT));
            assertEquals(1, jwksFetchCount.get(), "JWKS should be fetched once within TTL");

            TimeUnit.MILLISECONDS.sleep(250);
            validator.validateAndBuildActor(token);
            assertTrue(jwksFetchCount.get() >= 2, "JWKS should be fetched again after TTL expiry");
        } finally {
            server.stop(0);
        }
    }

    private static RSAKey generateRsaJwk(String kid) throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair pair = kpg.generateKeyPair();
        return new RSAKey.Builder((java.security.interfaces.RSAPublicKey) pair.getPublic())
            .privateKey((java.security.interfaces.RSAPrivateKey) pair.getPrivate())
            .keyID(kid)
            .build();
    }

    private static String signedToken(RSAKey rsaKey, String issuer, String audience, String subject) throws JOSEException {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
            .issuer(issuer)
            .audience(audience)
            .subject(subject)
            .claim("cognito:groups", List.of("AGENT"))
            .issueTime(java.util.Date.from(now))
            .expirationTime(java.util.Date.from(now.plusSeconds(300)))
            .build();

        SignedJWT jwt = new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType.JWT).keyID(rsaKey.getKeyID()).build(),
            claims
        );
        jwt.sign(new RSASSASigner(rsaKey.toPrivateKey()));
        return jwt.serialize();
    }

    private static void writeJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
