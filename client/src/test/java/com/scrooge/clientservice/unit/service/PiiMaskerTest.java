package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.scrooge.clientservice.service.LogField;
import com.scrooge.clientservice.service.PiiMasker;
import org.junit.jupiter.api.Test;

class PiiMaskerTest {

    @Test
    void masksNameKeepingFirstCharacter() {
        assertEquals("L**", PiiMasker.mask("firstName", "Lee"));
    }

    @Test
    void masksEmailWithFirstCharacterPerSectionAndFixedStarsAndPreservesCase() {
        assertEquals("J***@G***.COM", PiiMasker.mask(LogField.EMAIL, "John.Tan@Gmail.COM"));
    }

    @Test
    void stringFieldOverloadRemainsCompatible() {
        assertEquals("J***@G***.COM", PiiMasker.mask("email", "John.Tan@Gmail.COM"));
    }

    @Test
    void masksPhoneKeepingLastFourDigits() {
        assertEquals("******4567", PiiMasker.mask("phone", "6591234567"));
    }

    @Test
    void fullyRedactsAddress() {
        assertEquals("[REDACTED]", PiiMasker.mask("address", "123 Main Street"));
    }

    @Test
    void masksDateOfBirthKeepingYearOnly() {
        assertEquals("1999-**-**", PiiMasker.mask("dateOfBirth", "1999-04-21"));
    }

    @Test
    void leavesAllowedNonPiiFieldsRaw() {
        assertEquals("VERIFIED", PiiMasker.mask("verificationStatus", "VERIFIED"));
        assertEquals("Singapore", PiiMasker.mask("city", "Singapore"));
        assertEquals("12345", PiiMasker.mask("clientId", "12345"));
    }

    @Test
    void masksPostalCodeKeepingFirstTwoCharacters() {
        assertEquals("12****", PiiMasker.mask("postalCode", "123456"));
    }
}
