package com.scrooge.clientservice.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.scrooge.clientservice.fault.UnauthorizedException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

class CognitoJwtValidatorTest {

    @Test
    void buildsActorFromValidJwtClaims() {
        JwtDecoder decoder = token -> Jwt.withTokenValue(token)
                .subject("agent-sub")
                .header("alg", "none")
                .claim("aud", "client-service")
                .claim("cognito:groups", List.of("AGENT"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        CognitoJwtValidator validator = new CognitoJwtValidator(decoder, "client-service");

        RequestActor actor = validator.validateAndBuildActor("token");
        assertEquals("agent-sub", actor.subject());
    }

    @Test
    void rejectsTokenWithInvalidAudience() {
        JwtDecoder decoder = token -> Jwt.withTokenValue(token)
                .subject("agent-sub")
                .header("alg", "none")
                .claim("aud", "different-audience")
                .claim("cognito:groups", List.of("AGENT"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        CognitoJwtValidator validator = new CognitoJwtValidator(decoder, "client-service");

        assertThrows(UnauthorizedException.class, () -> validator.validateAndBuildActor("token"));
    }
}
