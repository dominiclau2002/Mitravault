package com.example.account.security;

import com.example.account.exception.UnauthorizedException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Converts a validated Spring Security {@link Jwt} into a domain {@link RequestActor}.
 * Mirrors the same pattern used in client-service's RequestActorResolver.
 */
public class RequestActorResolver {

    private RequestActorResolver() {}

    public static RequestActor fromJwt(Jwt jwt) {
        String subject = jwt.getSubject();
        if (subject == null || subject.isBlank()) {
            throw new UnauthorizedException("JWT is missing subject claim");
        }

        Set<UserRole> roles = extractRoles(jwt);
        if (roles.isEmpty()) {
            throw new UnauthorizedException("JWT has no recognised roles in cognito:groups");
        }

        return new RequestActor(subject, roles);
    }

    private static Set<UserRole> extractRoles(Jwt jwt) {
        Object rawGroups = jwt.getClaims().get("cognito:groups");
        if (rawGroups == null) {
            return EnumSet.noneOf(UserRole.class);
        }

        List<String> groupNames;
        if (rawGroups instanceof Collection<?>) {
            groupNames = ((Collection<?>) rawGroups).stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .collect(Collectors.toList());
        } else if (rawGroups instanceof String) {
            groupNames = List.of(((String) rawGroups).split(","));
        } else {
            return EnumSet.noneOf(UserRole.class);
        }

        return groupNames.stream()
                .map(UserRole::fromGroup)
                .filter(r -> r != null)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(UserRole.class)));
    }
}
