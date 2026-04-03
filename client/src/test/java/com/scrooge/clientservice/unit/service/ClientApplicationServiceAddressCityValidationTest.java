package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.scrooge.clientservice.fault.ValidationException;
import com.scrooge.clientservice.service.ClientCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClientApplicationServiceAddressCityValidationTest extends ClientApplicationServiceTestSupport {

    @Test
    void createClientAcceptsAddressWithAllowedCharacters() {
        ClientCommand request = validCreateCommand();
        request.setAddress("Blk 123, Main St. #05-10 (Tower A)");
        stubSaveAndAssignId(21L);

        assertDoesNotThrow(() -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsAddressWithDisallowedCharacters() {
        ClientCommand request = validCreateCommand();
        request.setAddress("123 Main Street @ Lobby");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsAddressWithNewline() {
        ClientCommand request = validCreateCommand();
        request.setAddress("123 Main Street\nUnit 10");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientAcceptsUnicodeCityName() {
        ClientCommand request = validCreateCommand();
        request.setCity("São Paulo");
        stubSaveAndAssignId(22L);

        assertDoesNotThrow(() -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsCityWithDigits() {
        ClientCommand request = validCreateCommand();
        request.setCity("Singapore2");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsCityWithUnsupportedSymbols() {
        ClientCommand request = validCreateCommand();
        request.setCity("Jurong@East");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }
}
