package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.fault.ValidationException;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.UserRole;
import com.scrooge.clientservice.service.ClientCommand;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClientApplicationServiceNormalizationTest extends ClientApplicationServiceTestSupport {

    @Test
    @SuppressWarnings("null")
    void createClientNormalizesFieldsBeforePersist() {
        ClientCommand request = validCreateCommand();
        request.setFirstName("  Jane  ");
        request.setLastName("  Doe  ");
        request.setEmail("  JANE.DOE@EXAMPLE.COM ");
        request.setPhone("+65 9123 4567");
        request.setGender("female");
        request.setCountry("  SG ");
        request.setPostalCode(" 123456 ");
        stubSaveAndAssignId(7L);

        service.createClient(request, agentActor());

        ArgumentCaptor<ClientEntity> captor = ArgumentCaptor.forClass(ClientEntity.class);
        verify(clientWriteService).saveAndFlush(captor.capture());
        ClientEntity saved = captor.getValue();
        assertEquals("Jane", saved.getFirstName());
        assertEquals("Doe", saved.getLastName());
        assertEquals("jane.doe@example.com", saved.getEmail());
        assertEquals("6591234567", saved.getPhone());
        assertEquals("Female", saved.getGender());
        assertEquals("SG", saved.getCountry());
        assertEquals("123456", saved.getPostalCode());
    }

    @Test
    void createClientRejectsDuplicatePhoneAfterNormalization() {
        ClientCommand request = validCreateCommand();
        request.setPhone("+65 9123 4567");
        when(clientRepository.existsByPhone("6591234567")).thenReturn(true);

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @ParameterizedTest(name = "phone input \"{0}\" normalizes to {1} for {2}")
    @MethodSource("phoneNormalizationCases")
    void createClientNormalizesPhoneBeforeDuplicateCheck(
            String rawPhone,
            String normalizedPhone,
            String country,
            String postalCode) {
        ClientCommand request = validCreateCommand();
        request.setPhone(rawPhone);
        request.setCountry(country);
        request.setPostalCode(postalCode);
        when(clientRepository.existsByPhone(normalizedPhone)).thenReturn(true);

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
        verify(clientRepository).existsByPhone(normalizedPhone);
    }

    @Test
    void updateClientNormalizesProvidedFieldsBeforePersist() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(9L);
        existing.setAgentId("agent-123");
        existing.setFirstName("Jane");
        existing.setLastName("Doe");
        existing.setDateOfBirth(LocalDate.now().minusYears(30));
        existing.setGender("Female");
        existing.setEmail("jane.doe@example.com");
        existing.setPhone("6591234567");
        existing.setAddress("10 Old Street");
        existing.setCity("Singapore");
        existing.setState("Central");
        existing.setCountry("SG");
        existing.setPostalCode("123456");

        when(clientRepository.findByClientIdAndAgentId(9L, "agent-123")).thenReturn(Optional.of(existing));
        when(clientWriteService.save(existing)).thenReturn(existing);

        ClientCommand request = new ClientCommand();
        request.setClientId(9L);
        request.setEmail("  NEW.EMAIL@EXAMPLE.COM  ");
        request.setPhone("(65) 9000-1111");
        request.setGender("  nonbinary ");
        request.setAddress("  11 Main Road  ");
        request.setCity("  Jurong East ");
        request.setState("  West ");
        request.setCountry(" SG ");
        request.setPostalCode(" 654321 ");

        Long id = service.updateClient(request, actor);

        assertEquals(9L, id);
        assertEquals("new.email@example.com", existing.getEmail());
        assertEquals("6590001111", existing.getPhone());
        assertEquals("Non-binary", existing.getGender());
        assertEquals("11 Main Road", existing.getAddress());
        assertEquals("Jurong East", existing.getCity());
        assertEquals("West", existing.getState());
        assertEquals("SG", existing.getCountry());
        assertEquals("654321", existing.getPostalCode());
    }

    private static Stream<Arguments> phoneNormalizationCases() {
        return Stream.of(
                Arguments.of("+65 9123 4567", "6591234567", "SG", "123456"),
                Arguments.of("+65 9123 4567   ", "6591234567", "SG", "123456"),
                Arguments.of("+65 9123 45  67 ", "6591234567", "SG", "123456"),
                Arguments.of("65 9123 4567", "6591234567", "SG", "123456"),
                Arguments.of("+65-9123-4567", "6591234567", "SG", "123456"),
                Arguments.of("(65) 9123 4567", "6591234567", "SG", "123456"),
                Arguments.of("+1 (415) 555-2671", "14155552671", "US", "10001"));
    }
}
