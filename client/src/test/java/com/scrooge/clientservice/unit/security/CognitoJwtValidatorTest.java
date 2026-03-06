package com.scrooge.clientservice.unit.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.scrooge.clientservice.fault.UnauthorizedException;
import com.scrooge.clientservice.security.CognitoJwtValidator;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.UserRole;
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

    @Test
    void acceptsAudienceAsListContainingExpected() {
        JwtDecoder decoder = token -> Jwt.withTokenValue(token)
                .subject("agent-sub")
                .header("alg", "none")
                .claim("aud", List.of("other-service", "client-service"))
                .claim("cognito:groups", List.of("AGENT"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        CognitoJwtValidator validator = new CognitoJwtValidator(decoder, "client-service");

        RequestActor actor = validator.validateAndBuildActor("token");
        assertEquals("agent-sub", actor.subject());
    }

    @Test
    void rejectsAudienceListWithoutExpected() {
        JwtDecoder decoder = token -> Jwt.withTokenValue(token)
                .subject("agent-sub")
                .header("alg", "none")
                .claim("aud", List.of("other-service"))
                .claim("cognito:groups", List.of("AGENT"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        CognitoJwtValidator validator = new CognitoJwtValidator(decoder, "client-service");

        assertThrows(UnauthorizedException.class, () -> validator.validateAndBuildActor("token"));
    }

    @Test
    void acceptsGroupsAsCommaSeparatedString() {
        JwtDecoder decoder = token -> Jwt.withTokenValue(token)
                .subject("agent-sub")
                .header("alg", "none")
                .claim("aud", "client-service")
                .claim("cognito:groups", "AGENT,ADMIN")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        CognitoJwtValidator validator = new CognitoJwtValidator(decoder, "client-service");

        RequestActor actor = validator.validateAndBuildActor("token");
        assertTrue(actor.roles().contains(UserRole.AGENT));
        assertTrue(actor.roles().contains(UserRole.ADMIN));
    }

    @Test
    void rejectsWhenMissingGroupsClaim() {
        JwtDecoder decoder = token -> Jwt.withTokenValue(token)
                .subject("agent-sub")
                .header("alg", "none")
                .claim("aud", "client-service")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        CognitoJwtValidator validator = new CognitoJwtValidator(decoder, "client-service");

        assertThrows(UnauthorizedException.class, () -> validator.validateAndBuildActor("token"));
    }

    @Test
    void rejectsUnknownRoleInGroups() {
        JwtDecoder decoder = token -> Jwt.withTokenValue(token)
                .subject("agent-sub")
                .header("alg", "none")
                .claim("aud", "client-service")
                .claim("cognito:groups", List.of("SUPERUSER"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        CognitoJwtValidator validator = new CognitoJwtValidator(decoder, "client-service");

        assertThrows(UnauthorizedException.class, () -> validator.validateAndBuildActor("token"));
    }

    @Test
    @SuppressWarnings("null")
    void rejectsWhenDecoderReturnsNull() {
        JwtDecoder decoder = token -> null;
        CognitoJwtValidator validator = new CognitoJwtValidator(decoder, "client-service");

        assertThrows(UnauthorizedException.class, () -> validator.validateAndBuildActor("token"));
    }

    @Test
    void rejectsWhenDecoderThrows() {
        JwtDecoder decoder = token -> {
            throw new RuntimeException("decode failed");
        };
        CognitoJwtValidator validator = new CognitoJwtValidator(decoder, "client-service");

        assertThrows(UnauthorizedException.class, () -> validator.validateAndBuildActor("token"));
    }

    @Test
    void rejectsWhenSubjectMissing() {
        JwtDecoder decoder = token -> Jwt.withTokenValue(token)
                .header("alg", "none")
                .claim("aud", "client-service")
                .claim("cognito:groups", List.of("AGENT"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        CognitoJwtValidator validator = new CognitoJwtValidator(decoder, "client-service");

        assertThrows(UnauthorizedException.class, () -> validator.validateAndBuildActor("token"));
    }

    @Test
    void rejectsWhenSubjectBlank() {
        JwtDecoder decoder = token -> Jwt.withTokenValue(token)
                .header("alg", "none")
                .claim("sub", "   ")
                .claim("aud", "client-service")
                .claim("cognito:groups", List.of("AGENT"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        CognitoJwtValidator validator = new CognitoJwtValidator(decoder, "client-service");

        assertThrows(UnauthorizedException.class, () -> validator.validateAndBuildActor("token"));
    }
}
