package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.scrooge.clientservice.fault.ValidationException;
import com.scrooge.clientservice.service.ClientCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClientApplicationServiceLengthBoundsValidationTest extends ClientApplicationServiceTestSupport {

    @Test
    void createClientRejectsEmailLongerThan254Characters() {
        ClientCommand request = validCreateCommand();
        request.setEmail("a".repeat(243) + "@example.com");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsStateLongerThan60Characters() {
        ClientCommand request = validCreateCommand();
        request.setState("A".repeat(61));

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsCountryLongerThan56Characters() {
        ClientCommand request = validCreateCommand();
        request.setCountry("A".repeat(57));

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientAcceptsNonIsoCountryNameWithinBounds() {
        ClientCommand request = validCreateCommand();
        request.setCountry("United States");
        request.setPostalCode("10001");
        request.setPhone("14155552671");
        stubSaveAndAssignId(31L);

        assertDoesNotThrow(() -> service.createClient(request, agentActor()));
    }
}
