package com.scrooge.clientservice.security;

public enum UserRole {
    ADMIN,
    AGENT;

    // standardises the role names so that subsequent comparisons work easily
    public static UserRole fromGroup(String rawValue) {
        return UserRole.valueOf(rawValue.trim().toUpperCase());
    }
}
