package com.scrooge.clientservice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.entity.VerificationStatus;
import com.scrooge.clientservice.fault.ValidationException;
import com.scrooge.clientservice.repository.ClientRepository;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.UserRole;
import com.scrooge.clientservice.soap.Messages;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClientApplicationServiceTest {

    @Mock
    private ClientRepository clientRepository;

    @Mock
    private LogService logService;

    private ClientApplicationService service;

    @BeforeEach
    void setUp() {
        service = new ClientApplicationService(clientRepository, new OwnershipGuard(), logService);
    }

    @Test
    @SuppressWarnings("null")
    void createClientSetsAgentFromJwtSubjectForAgentRole() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        Messages.CreateClientRequest request = new Messages.CreateClientRequest();
        request.setFirstName("Jane");
        request.setLastName("Doe");
        request.setDateOfBirth(LocalDate.now().minusYears(30));
        request.setGender("Female");
        request.setEmail("jane.doe@example.com");
        request.setPhone("1234567890");
        request.setAddress("123 Main Street");
        request.setCity("Singapore");
        request.setState("SG");
        request.setCountry("SG");
        request.setPostalCode("123456");

        when(clientRepository.saveAndFlush(any(ClientEntity.class))).thenAnswer(invocation -> {
            ClientEntity entity = Objects.requireNonNull(
                    invocation.getArgument(0, ClientEntity.class), "saved entity");
            entity.setClientId(42L);
            return entity;
        });

        Long id = service.createClient(request, actor);
        assertEquals(42L, id);
    }

    @Test
    void updateClientWithoutClientIdFailsValidation() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        Messages.UpdateClientRequest request = new Messages.UpdateClientRequest();
        request.setFirstName("John");
        request.setLastName("Smith");

        assertThrows(ValidationException.class, () -> service.updateClient(request, actor));
    }

    @Test
    @SuppressWarnings("null")
    void updateClientWithPartialFieldsSucceeds() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(5L);
        existing.setAgentId("agent-123");
        existing.setFirstName("Jane");
        existing.setLastName("Doe");
        existing.setDateOfBirth(LocalDate.now().minusYears(30));
        existing.setGender("Female");
        existing.setEmail("jane.doe@example.com");
        existing.setPhone("1234567890");
        existing.setAddress("123 Main Street");
        existing.setCity("Singapore");
        existing.setState("SG");
        existing.setCountry("Singapore");
        existing.setPostalCode("123456");

        when(clientRepository.findById(5L)).thenReturn(Optional.of(existing));
        when(clientRepository.save(any(ClientEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Messages.UpdateClientRequest request = new Messages.UpdateClientRequest();
        request.setClientId(5L);
        request.setFirstName("Janet");

        Long id = service.updateClient(request, actor);
        assertEquals(5L, id);
        assertEquals("Janet", existing.getFirstName());
        assertEquals("Doe", existing.getLastName());
    }

    @Test
    void updateVerificationStatusDisallowsRegression() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(10L);
        existing.setAgentId("agent-123");
        existing.setVerificationStatus(VerificationStatus.VERIFIED);
        when(clientRepository.findById(10L)).thenReturn(Optional.of(existing));

        assertThrows(ValidationException.class,
                () -> service.updateVerificationStatus(10L, "PENDING", actor));
    }
}
