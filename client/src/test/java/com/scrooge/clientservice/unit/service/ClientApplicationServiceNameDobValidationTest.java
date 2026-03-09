package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.scrooge.clientservice.fault.ValidationException;
import com.scrooge.clientservice.service.ClientCommand;
import java.time.LocalDate;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClientApplicationServiceNameDobValidationTest extends ClientApplicationServiceTestSupport {

    @Test
    void createClientAcceptsNameBoundaries() {
        ClientCommand request = validCreateCommand();
        request.setFirstName("Jo");
        request.setLastName("A".repeat(50));
        stubSaveAndAssignId(3L);

        Long id = service.createClient(request, agentActor());
        assertEquals(3L, id);
    }

    @Test
    void createClientRejectsFirstNameTooShort() {
        ClientCommand request = validCreateCommand();
        request.setFirstName("J");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsLastNameTooLong() {
        ClientCommand request = validCreateCommand();
        request.setLastName("A".repeat(51));

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @ParameterizedTest(name = "rejects non-alphabet firstName: {0}")
    @MethodSource("invalidNameInputs")
    void createClientRejectsFirstNameContainingNonAlphabetCharacters(String invalidName) {
        ClientCommand request = validCreateCommand();
        request.setFirstName(invalidName);

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @ParameterizedTest(name = "rejects non-alphabet lastName: {0}")
    @MethodSource("invalidNameInputs")
    void createClientRejectsLastNameContainingNonAlphabetCharacters(String invalidName) {
        ClientCommand request = validCreateCommand();
        request.setLastName(invalidName);

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientAcceptsAgeBoundaries18And100() {
        ClientCommand age18 = validCreateCommand();
        age18.setDateOfBirth(LocalDate.now().minusYears(18));
        stubSaveAndAssignId(4L);
        Assertions.assertDoesNotThrow(() -> service.createClient(age18, agentActor()));

        ClientCommand age100 = validCreateCommand();
        age100.setDateOfBirth(LocalDate.now().minusYears(100));
        stubSaveAndAssignId(5L);
        Assertions.assertDoesNotThrow(() -> service.createClient(age100, agentActor()));
    }

    @Test
    void createClientRejectsAgeBelow18() {
        ClientCommand request = validCreateCommand();
        request.setDateOfBirth(LocalDate.now().minusYears(17));

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsAgeAbove100() {
        ClientCommand request = validCreateCommand();
        request.setDateOfBirth(LocalDate.now().minusYears(101));

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    private static Stream<Arguments> invalidNameInputs() {
        return Stream.of(
                Arguments.of("Jo3"),
                Arguments.of("J@ne"),
                Arguments.of("O'Neil"),
                Arguments.of("Anne-Marie"),
                Arguments.of("Li."),
                Arguments.of("John_Doe"),
                Arguments.of("A#"),
                Arguments.of("123"),
                Arguments.of("!@"));
    }
}
