package com.scrooge.clientservice.service;

import java.time.LocalDate;

/**
 * Field-aware masking policy for audit logs.
 * Defaults to full redaction for unknown/sensitive fields.
 */
public final class PiiMasker {
    private static final String REDACTED = "[REDACTED]";

    private PiiMasker() {
    }

    public static String mask(String fieldName, Object rawValue) {
        return mask(LogField.fromFieldName(fieldName).orElse(null), rawValue);
    }

    public static String mask(LogField field, Object rawValue) {
        if (rawValue == null) {
            return null;
        }
        String value = String.valueOf(rawValue);
        if (value.isBlank()) {
            return value;
        }
        if (field == null) {
            return REDACTED;
        }
        return switch (field) {
            case FIRST_NAME, LAST_NAME, NAME -> maskName(value);
            case EMAIL -> maskEmail(value);
            case PHONE, PHONE_NUMBER -> maskPhone(value);
            case ADDRESS -> REDACTED;
            case DATE_OF_BIRTH, DOB -> maskDateOfBirth(value);
            case POSTAL_CODE -> maskPostalCode(value);
            case GENDER, COUNTRY, STATE, CITY,
                 VERIFICATION_STATUS,
                 AGENT_ID, CLIENT_ID -> value;
            default -> REDACTED;
        };
    }

    private static String maskName(String value) {
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return trimmed;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(trimmed.charAt(0));
        for (int i = 1; i < trimmed.length(); i++) {
            sb.append('*');
        }
        return sb.toString();
    }

    private static String maskEmail(String email) {
        String trimmed = email.trim();
        int at = trimmed.indexOf('@');
        if (at <= 0 || at == trimmed.length() - 1) {
            return REDACTED;
        }
        String local = trimmed.substring(0, at);
        String domain = trimmed.substring(at + 1);
        int dot = domain.lastIndexOf('.');
        if (dot <= 0 || dot == domain.length() - 1) {
            return REDACTED;
        }
        String domainLabel = domain.substring(0, dot);
        String tld = domain.substring(dot);
        return firstPlusFixedStars(local) + "@" + firstPlusFixedStars(domainLabel) + tld;
    }

    private static String firstPlusFixedStars(String value) {
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return "***";
        }
        return trimmed.charAt(0) + "***";
    }

    private static String maskPhone(String phone) {
        String digits = phone.replaceAll("\\D", "");
        if (digits.isEmpty()) {
            return REDACTED;
        }
        if (digits.length() <= 4) {
            return "*".repeat(digits.length());
        }
        String last4 = digits.substring(digits.length() - 4);
        return "*".repeat(digits.length() - 4) + last4;
    }

    private static String maskDateOfBirth(String value) {
        try {
            LocalDate date = LocalDate.parse(value);
            return date.getYear() + "-**-**";
        } catch (Exception ignore) {
            return REDACTED;
        }
    }

    private static String maskPostalCode(String value) {
        String trimmed = value.trim();
        if (trimmed.length() <= 2) {
            return "*".repeat(trimmed.length());
        }
        return trimmed.substring(0, 2) + "*".repeat(trimmed.length() - 2);
    }
}
