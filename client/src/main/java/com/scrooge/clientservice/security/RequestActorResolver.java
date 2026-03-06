package com.scrooge.clientservice.security;

import com.scrooge.clientservice.fault.UnauthorizedException;
import java.util.Collection;
import java.util.EnumSet;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Maps an authenticated JWT into RequestActor used by application services.
 */
public final class RequestActorResolver {
    private RequestActorResolver() {
    }

    /**
     * Builds RequestActor from JWT claims.
     */
    public static RequestActor fromJwt(Jwt jwt) {
        if (jwt == null || jwt.getSubject() == null || jwt.getSubject().isBlank()) {
            throw new UnauthorizedException("Missing subject claim");
        }
        EnumSet<UserRole> roles = EnumSet.noneOf(UserRole.class);
        Object groups = jwt.getClaims().get("cognito:groups");
        if (groups instanceof Collection<?> values) {
            for (Object value : values) {
                if (value != null) {
                    roles.add(UserRole.fromGroup(String.valueOf(value)));
                }
            }
        } else if (groups instanceof String text) {
            for (String rawRole : text.split(",")) {
                if (!rawRole.isBlank()) {
                    roles.add(UserRole.fromGroup(rawRole));
                }
            }
        }
        if (roles.isEmpty()) {
            throw new UnauthorizedException("Missing role claims");
        }
        return new RequestActor(jwt.getSubject(), roles);
    }
}

