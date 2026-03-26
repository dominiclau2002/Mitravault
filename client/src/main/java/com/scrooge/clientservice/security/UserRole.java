package com.scrooge.clientservice.security;

public enum UserRole {
    ADMIN,
    AGENT;

    // standardises the role names so that subsequent comparisons work easily
    // ROOT_ADMIN maps to ADMIN; unknown groups return null (caller should skip nulls)
    public static UserRole fromGroup(String rawValue) {
        String normalized = rawValue.trim().toUpperCase();
        if ("ROOT_ADMIN".equals(normalized)) {
            return ADMIN;
        }
        try {
            return UserRole.valueOf(normalized);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
