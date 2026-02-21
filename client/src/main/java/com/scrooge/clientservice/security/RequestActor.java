package com.scrooge.clientservice.security;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

// represents the authenticated user making the request
public class RequestActor {
    private final String subject;
    private final Set<UserRole> roles;

    public RequestActor(String subject, Set<UserRole> roles) {
        this.subject = subject;
        this.roles = Collections.unmodifiableSet(EnumSet.copyOf(roles));
    }

    public String subject() {
        return subject;
    }

    public Set<UserRole> roles() {
        return roles;
    }

    public boolean hasRole(UserRole role) {
        return roles.contains(role);
    }
}
