package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.scrooge.clientservice.fault.ValidationException;
import com.scrooge.clientservice.service.ClientCommand;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClientApplicationServicePhoneValidationTest extends ClientApplicationServiceTestSupport {

    @Test
    void createClientAcceptsPhoneBoundaryAtMinTenDigits() {
        ClientCommand request = validCreateCommand();
        request.setPhone("6591234567");
        stubSaveAndAssignId(1L);

        Long id = service.createClient(request, agentActor());
        assertEquals(1L, id);
    }

    @Test
    void createClientAcceptsPhoneBoundaryAtMaxForGb() {
        ClientCommand request = validCreateCommand();
        request.setCountry("GB");
        request.setPhone("447911123456");
        request.setPostalCode("SW1A 1AA");
        stubSaveAndAssignId(2L);

        Long id = service.createClient(request, agentActor());
        assertEquals(2L, id);
    }

    @ParameterizedTest(name = "{0} accepts min and max phone lengths")
    @MethodSource("countryPhoneLengthBoundaries")
    void createClientAcceptsCountrySpecificPhoneLengthBoundaries(
            String country,
            String dialingCode,
            int minDigits,
            int maxDigits,
            String postalCode) {
        ClientCommand minRequest = validCreateCommand();
        minRequest.setCountry(country);
        minRequest.setPostalCode(postalCode);
        minRequest.setPhone(phoneWithTotalLength(dialingCode, minDigits));
        stubSaveAndAssignId(100L);
        Assertions.assertDoesNotThrow(() -> service.createClient(minRequest, agentActor()));

        ClientCommand maxRequest = validCreateCommand();
        maxRequest.setCountry(country);
        maxRequest.setPostalCode(postalCode);
        maxRequest.setPhone(phoneWithTotalLength(dialingCode, maxDigits));
        stubSaveAndAssignId(101L);
        Assertions.assertDoesNotThrow(() -> service.createClient(maxRequest, agentActor()));
    }

    @ParameterizedTest(name = "{0} rejects below-min phone length")
    @MethodSource("countryPhoneLengthBoundaries")
    void createClientRejectsPhoneLengthBelowCountryMinimum(
            String country,
            String dialingCode,
            int minDigits,
            int maxDigits,
            String postalCode) {
        ClientCommand request = validCreateCommand();
        request.setCountry(country);
        request.setPostalCode(postalCode);
        request.setPhone(phoneWithTotalLength(dialingCode, minDigits - 1));

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @ParameterizedTest(name = "{0} rejects above-max phone length")
    @MethodSource("countryPhoneLengthBoundaries")
    void createClientRejectsPhoneLengthAboveCountryMaximum(
            String country,
            String dialingCode,
            int minDigits,
            int maxDigits,
            String postalCode) {
        ClientCommand request = validCreateCommand();
        request.setCountry(country);
        request.setPostalCode(postalCode);
        request.setPhone(phoneWithTotalLength(dialingCode, maxDigits + 1));

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsPhoneBelowMinimumLength() {
        ClientCommand request = validCreateCommand();
        request.setPhone("123456789");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsPhoneAboveMaximumLength() {
        ClientCommand request = validCreateCommand();
        request.setPhone("1234567890123456");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsPhoneWhenCountryCodeDoesNotMatchProfileCountry() {
        ClientCommand request = validCreateCommand();
        request.setCountry("SG");
        request.setPhone("60123456789");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsPhoneWhenCountryMissing() {
        ClientCommand request = validCreateCommand();
        request.setCountry(null);
        request.setPhone("6591234567");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    private static Stream<Arguments> countryPhoneLengthBoundaries() {
        return Stream.of(
                Arguments.of("SG", "65", 10, 10, "123456"),
                Arguments.of("MY", "60", 11, 12, "50450"),
                Arguments.of("ID", "62", 11, 13, "40115"),
                Arguments.of("TH", "66", 11, 11, "10110"),
                Arguments.of("PH", "63", 12, 13, "1000"),
                Arguments.of("VN", "84", 11, 11, "700000"),
                Arguments.of("IN", "91", 12, 12, "560001"),
                Arguments.of("AU", "61", 11, 11, "3000"),
                Arguments.of("US", "1", 11, 11, "10001"),
                Arguments.of("CA", "1", 11, 11, "M5V 3L9"),
                Arguments.of("GB", "44", 11, 12, "SW1A 1AA"));
    }

    private static String phoneWithTotalLength(String dialingCode, int totalDigits) {
        int localDigits = totalDigits - dialingCode.length();
        return dialingCode + "7".repeat(Math.max(localDigits, 0));
    }
}
