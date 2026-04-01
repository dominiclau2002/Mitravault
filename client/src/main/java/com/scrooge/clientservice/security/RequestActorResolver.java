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

    private static String firstStringClaim(Jwt jwt, String... keys) {
        if (jwt == null) {
            return null;
        }
        for (String key : keys) {
            Object value = jwt.getClaims().get(key);
            if (value instanceof String text && !text.isBlank()) {
                return text;
            }
        }
        return null;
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
        // For "admin dashboard shows agents under admin" audit queries, we carry an optional adminId
        // custom claim so downstream audit logs can be indexed by admin.
        String adminId = firstStringClaim(jwt, "custom:admin_id", "custom:adminId", "admin_id", "adminId");
        return new RequestActor(jwt.getSubject(), roles, adminId);
    }
}

