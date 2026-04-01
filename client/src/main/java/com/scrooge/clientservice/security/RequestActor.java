package com.scrooge.clientservice.security;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

// represents the authenticated user making the request
public class RequestActor {
    private final String subject;
    private final Set<UserRole> roles;
    private final String adminId;

    public RequestActor(String subject, Set<UserRole> roles) {
        this.subject = subject;
        this.roles = Collections.unmodifiableSet(EnumSet.copyOf(roles));
        this.adminId = null;
    }

    public RequestActor(String subject, Set<UserRole> roles, String adminId) {
        this.subject = subject;
        this.roles = Collections.unmodifiableSet(EnumSet.copyOf(roles));
        this.adminId = adminId != null && !adminId.isBlank() ? adminId : null;
    }

    public String subject() {
        return subject;
    }

    public Set<UserRole> roles() {
        return roles;
    }

    /**
     * Optional supervisor/tenant admin identifier for AGENT requests.
     * Populated from JWT custom claims when available.
     */
    public String adminId() {
        return adminId;
    }

    public boolean hasRole(UserRole role) {
        return roles.contains(role);
    }
}
