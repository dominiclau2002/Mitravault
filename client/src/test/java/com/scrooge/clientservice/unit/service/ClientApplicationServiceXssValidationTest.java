package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.fault.ValidationException;
import com.scrooge.clientservice.service.ClientCommand;
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClientApplicationServiceXssValidationTest extends ClientApplicationServiceTestSupport {

    @ParameterizedTest(name = "create rejects markup payload in {0}")
    @MethodSource("createMarkupPayloadCases")
    void createClientRejectsMarkupPayload(String field, Consumer<ClientCommand> mutator) {
        ClientCommand request = validCreateCommand();
        mutator.accept(request);

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @ParameterizedTest(name = "update rejects markup payload in {0}")
    @MethodSource("updateMarkupPayloadCases")
    void updateClientRejectsMarkupPayload(String field, Consumer<ClientCommand> mutator) {
        ClientEntity existing = existingClient(99L);
        when(clientRepository.findByClientIdAndAgentId(99L, "agent-123")).thenReturn(Optional.of(existing));

        ClientCommand request = new ClientCommand();
        request.setClientId(99L);
        mutator.accept(request);

        assertThrows(ValidationException.class, () -> service.updateClient(request, agentActor()));
    }

    @Test
    @SuppressWarnings("null")
    void createClientAcceptsPlainTextThatContainsNoMarkup() {
        ClientCommand request = validCreateCommand();
        request.setAddress("11 Main Road #03-10");
        request.setCity("Jurong East");
        request.setState("West Region");
        stubSaveAndAssignId(101L);

        service.createClient(request, agentActor());
    }

    private static Stream<Arguments> createMarkupPayloadCases() {
        return Stream.of(
                Arguments.of("address-script-tag", (Consumer<ClientCommand>) c -> c.setAddress("<script>alert(1)</script>")),
                Arguments.of("city-html-tag", (Consumer<ClientCommand>) c -> c.setCity("<b>Singapore</b>")),
                Arguments.of("state-javascript-protocol", (Consumer<ClientCommand>) c -> c.setState("javascript:alert(1)")),
                Arguments.of("country-event-handler", (Consumer<ClientCommand>) c -> c.setCountry("SG onload=alert(1)")),
                Arguments.of("postalCode-image-onerror", (Consumer<ClientCommand>) c -> c.setPostalCode("<img src=x onerror=alert(1)>")));
    }

    private static Stream<Arguments> updateMarkupPayloadCases() {
        return Stream.of(
                Arguments.of("firstName-script-tag", (Consumer<ClientCommand>) c -> c.setFirstName("<script>alert(1)</script>")),
                Arguments.of("lastName-html-tag", (Consumer<ClientCommand>) c -> c.setLastName("<i>Doe</i>")),
                Arguments.of("address-javascript-protocol", (Consumer<ClientCommand>) c -> c.setAddress("javascript:alert(1)")),
                Arguments.of("city-event-handler", (Consumer<ClientCommand>) c -> c.setCity("Singapore onmouseover=alert(1)")));
    }

    private static ClientEntity existingClient(Long id) {
        ClientEntity existing = new ClientEntity();
        existing.setClientId(id);
        existing.setAgentId("agent-123");
        existing.setFirstName("Jane");
        existing.setLastName("Doe");
        existing.setDateOfBirth(LocalDate.now().minusYears(30));
        existing.setGender("Female");
        existing.setEmail("jane.doe@example.com");
        existing.setPhone("6591234567");
        existing.setAddress("123 Main Street");
        existing.setCity("Singapore");
        existing.setState("Central");
        existing.setCountry("SG");
        existing.setPostalCode("123456");
        return existing;
    }
}
