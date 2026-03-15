package com.scrooge.clientservice.service;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;
import java.util.Optional;

public enum LogField {
    CLIENT_ID("clientId"),
    FIRST_NAME("firstName"),
    LAST_NAME("lastName"),
    DATE_OF_BIRTH("dateOfBirth"),
    GENDER("gender"),
    EMAIL("email"),
    PHONE("phone"),
    ADDRESS("address"),
    CITY("city"),
    STATE("state"),
    COUNTRY("country"),
    POSTAL_CODE("postalCode"),
    VERIFICATION_STATUS("verificationStatus"),
    AGENT_ID("agentId"),
    NAME("name"),
    DOB("dob"),
    PHONE_NUMBER("phoneNumber");

    private final String wireName;

    LogField(String wireName) {
        this.wireName = wireName;
    }

    @JsonValue
    public String wireName() {
        return wireName;
    }

    public static Optional<LogField> fromFieldName(String fieldName) {
        if (fieldName == null) {
            return Optional.empty();
        }
        String normalized = fieldName.trim();
        return Arrays.stream(values())
                .filter(value -> value.wireName.equalsIgnoreCase(normalized))
                .findFirst();
    }
}
