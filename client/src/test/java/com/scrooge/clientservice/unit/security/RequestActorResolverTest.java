package com.scrooge.clientservice.unit.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.scrooge.clientservice.fault.UnauthorizedException;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.RequestActorResolver;
import com.scrooge.clientservice.security.UserRole;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class RequestActorResolverTest {

    @Test
    void fromJwtRejectsNullJwt() {
        assertThrows(UnauthorizedException.class, () -> RequestActorResolver.fromJwt(null));
    }

    @Test
    void fromJwtRejectsMissingSubject() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("cognito:groups", List.of("AGENT"))
                .build();

        assertThrows(UnauthorizedException.class, () -> RequestActorResolver.fromJwt(jwt));
    }

    @Test
    void fromJwtRejectsBlankSubject() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("sub", "   ")
                .claim("cognito:groups", List.of("AGENT"))
                .build();

        assertThrows(UnauthorizedException.class, () -> RequestActorResolver.fromJwt(jwt));
    }

    @Test
    void fromJwtRejectsMissingGroupsClaim() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("sub", "agent-1")
                .build();

        assertThrows(UnauthorizedException.class, () -> RequestActorResolver.fromJwt(jwt));
    }

    @Test
    void fromJwtRejectsUnsupportedGroupsType() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("sub", "agent-1")
                .claim("cognito:groups", 123)
                .build();

        assertThrows(UnauthorizedException.class, () -> RequestActorResolver.fromJwt(jwt));
    }

    @Test
    void fromJwtAcceptsCommaSeparatedGroupsWithWhitespaceAndBlankEntries() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("sub", "agent-1")
                .claim("cognito:groups", " AGENT , , ADMIN ")
                .build();

        RequestActor actor = RequestActorResolver.fromJwt(jwt);
        assertEquals("agent-1", actor.subject());
        assertTrue(actor.roles().contains(UserRole.AGENT));
        assertTrue(actor.roles().contains(UserRole.ADMIN));
    }

    @Test
    void fromJwtAcceptsCollectionGroups() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("sub", "agent-2")
                .claim("cognito:groups", List.of("AGENT"))
                .build();

        RequestActor actor = RequestActorResolver.fromJwt(jwt);
        assertEquals("agent-2", actor.subject());
        assertTrue(actor.roles().contains(UserRole.AGENT));
    }
}
