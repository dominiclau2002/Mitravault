package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.scrooge.clientservice.fault.ValidationException;
import com.scrooge.clientservice.service.ClientCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClientApplicationServicePostalValidationTest extends ClientApplicationServiceTestSupport {

    @Test
    void createClientRejectsSingaporePostalCodeNotSixDigits() {
        ClientCommand request = validCreateCommand();
        request.setCountry("SG");
        request.setPostalCode("12345");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientAcceptsUsZipPlus4Format() {
        ClientCommand request = validCreateCommand();
        request.setCountry("US");
        request.setPhone("14155552671");
        request.setPostalCode("02115-1234");
        stubSaveAndAssignId(6L);

        Long id = service.createClient(request, agentActor());
        assertEquals(6L, id);
    }

    @Test
    void createClientRejectsUsInvalidPostalFormat() {
        ClientCommand request = validCreateCommand();
        request.setCountry("US");
        request.setPhone("14155552671");
        request.setPostalCode("1234");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsPostalCodeWhenCountryMissing() {
        ClientCommand request = validCreateCommand();
        request.setCountry(null);
        request.setPostalCode("123456");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsUnsupportedCountryForPhoneAndPostalValidation() {
        ClientCommand request = validCreateCommand();
        request.setCountry("Atlantis");
        request.setPhone("6591234567");
        request.setPostalCode("123456");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }
}
