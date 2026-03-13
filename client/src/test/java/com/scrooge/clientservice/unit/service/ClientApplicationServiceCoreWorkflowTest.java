package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.entity.VerificationStatus;
import com.scrooge.clientservice.fault.ForbiddenException;
import com.scrooge.clientservice.fault.NotFoundException;
import com.scrooge.clientservice.fault.ValidationException;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.UserRole;
import com.scrooge.clientservice.service.ClientCommand;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClientApplicationServiceCoreWorkflowTest extends ClientApplicationServiceTestSupport {

    @Test
    @SuppressWarnings("null")
    void createClientSetsAgentFromJwtSubjectForAgentRole() {
        ClientCommand request = validCreateCommand();
        stubSaveAndAssignId(42L);

        Long id = service.createClient(request, agentActor());
        assertEquals(42L, id);

        ArgumentCaptor<ClientEntity> captor = ArgumentCaptor.forClass(ClientEntity.class);
        verify(clientRepository).saveAndFlush(captor.capture());
        ClientEntity saved = captor.getValue();
        assertEquals("agent-123", saved.getAgentId());
        assertEquals(VerificationStatus.PENDING, saved.getVerificationStatus());
    }

    @Test
    void createClientRejectsDuplicateEmail() {
        ClientCommand request = validCreateCommand();
        when(clientRepository.existsByEmailIgnoreCase("jane.doe@example.com")).thenReturn(true);

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsNonAgentRole() {
        RequestActor admin = new RequestActor("admin-1", EnumSet.of(UserRole.ADMIN));
        ClientCommand request = validCreateCommand();

        assertThrows(ForbiddenException.class, () -> service.createClient(request, admin));
    }

    @Test
    void updateClientWithoutClientIdFailsValidation() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientCommand request = new ClientCommand();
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
        existing.setPhone("6591234567");
        existing.setAddress("123 Main Street");
        existing.setCity("Singapore");
        existing.setState("SG");
        existing.setCountry("Singapore");
        existing.setPostalCode("123456");

        when(clientRepository.findByClientIdAndAgentId(5L, "agent-123")).thenReturn(Optional.of(existing));
        when(clientRepository.save(any(ClientEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ClientCommand request = new ClientCommand();
        request.setClientId(5L);
        request.setFirstName("Janet");

        Long id = service.updateClient(request, actor);
        assertEquals(5L, id);
        assertEquals("Janet", existing.getFirstName());
        assertEquals("Doe", existing.getLastName());
        verify(clientReadCache).evictOwnedClient("agent-123", 5L);
    }

    @Test
    void updateVerificationStatusDisallowsRegression() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(10L);
        existing.setAgentId("agent-123");
        existing.setVerificationStatus(VerificationStatus.VERIFIED);
        when(clientRepository.findByClientIdAndAgentId(10L, "agent-123")).thenReturn(Optional.of(existing));

        assertThrows(ValidationException.class,
                () -> service.updateVerificationStatus(10L, VerificationStatus.PENDING, actor));
    }

    @Test
    void getClientAsWrongOwnerReturnsNotFound() {
        RequestActor actor = new RequestActor("agent-456", EnumSet.of(UserRole.AGENT));
        when(clientRepository.findByClientIdAndAgentId(11L, "agent-456")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.getClient(11L, actor));
        verify(clientReadCache).getOwnedClient("agent-456", 11L);
    }

    @Test
    void getClientUsesReadCache() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(12L);
        existing.setAgentId("agent-123");
        when(clientRepository.findByClientIdAndAgentId(12L, "agent-123")).thenReturn(Optional.of(existing));

        ClientEntity result = service.getClient(12L, actor);

        assertEquals(12L, result.getClientId());
        verify(clientReadCache).getOwnedClient("agent-123", 12L);
        verify(clientRepository).findByClientIdAndAgentId(12L, "agent-123");
    }

    @Test
    void getClientWithNonAgentRoleIsForbidden() {
        RequestActor admin = new RequestActor("admin-1", EnumSet.of(UserRole.ADMIN));
        assertThrows(ForbiddenException.class, () -> service.getClient(11L, admin));
    }

    @Test
    @SuppressWarnings("null")
    void updateVerificationStatusEvictsCacheOnSuccess() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(13L);
        existing.setAgentId("agent-123");
        existing.setVerificationStatus(VerificationStatus.PENDING);
        when(clientRepository.findByClientIdAndAgentId(13L, "agent-123")).thenReturn(Optional.of(existing));
        when(clientRepository.save(any(ClientEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.updateVerificationStatus(13L, VerificationStatus.VERIFIED, actor);

        verify(clientReadCache).evictOwnedClient("agent-123", 13L);
    }

    @Test
    void deleteClientEvictsCache() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(14L);
        existing.setAgentId("agent-123");
        when(clientRepository.findByClientIdAndAgentId(14L, "agent-123")).thenReturn(Optional.of(existing));

        boolean deleted = service.deleteClient(14L, actor);

        assertEquals(true, deleted);
        verify(clientReadCache).evictOwnedClient("agent-123", 14L);
    }
}
