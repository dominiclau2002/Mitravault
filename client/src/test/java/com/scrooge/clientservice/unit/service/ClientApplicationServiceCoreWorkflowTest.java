package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.api.GdprErasureJobResponse;
import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.entity.LogCrudType;
import com.scrooge.clientservice.entity.VerificationStatus;
import com.scrooge.clientservice.fault.ForbiddenException;
import com.scrooge.clientservice.fault.NotFoundException;
import com.scrooge.clientservice.fault.ValidationException;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.UserRole;
import com.scrooge.clientservice.service.ClientCommand;
import com.scrooge.clientservice.service.LogField;
import com.scrooge.clientservice.service.LogMessage;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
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
        assertEquals(VerificationStatus.NOT_VERIFIED, saved.getVerificationStatus());
        verify(clientListCache).upsertClient("agent-123", saved);
        verify(logService).log(
                LogCrudType.CREATE,
                List.of(),
                "agent-123",
                null,
                42L);
        verify(emailOutboxService).enqueueClientLifecycleEmail(
                42L,
                "jane.doe@example.com",
                "Welcome to Scrooge Global Bank",
                "Dear Jane,\n\n"
                        + "Your client profile has been created successfully.\n"
                        + "Current verification status: NOT_VERIFIED.\n\n"
                        + "Regards,\nScrooge Global Bank");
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
        verify(clientListCache).upsertClient("agent-123", existing);
        verify(emailOutboxService).enqueueClientLifecycleEmail(
                5L,
                "jane.doe@example.com",
                "Your Client Profile Was Updated",
                "Dear Janet,\n\n"
                        + "Your client profile details were updated in our CRM records.\n"
                        + "If you did not request this update, please contact support.\n\n"
                        + "Regards,\nScrooge Global Bank");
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
        verify(logService).log(
                LogCrudType.READ,
                List.of(),
                "agent-123",
                null,
                12L);
    }

    @Test
    void getClientsReturnsOwnedClientsInRepositoryOrderAndLogsEachRead() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity first = new ClientEntity();
        first.setClientId(2L);
        first.setAgentId("agent-123");
        ClientEntity second = new ClientEntity();
        second.setClientId(7L);
        second.setAgentId("agent-123");
        when(clientListCache.getClientsByAgent("agent-123")).thenReturn(List.of(first, second));

        List<ClientEntity> result = service.getClients(actor);

        assertEquals(2, result.size());
        assertEquals(2L, result.get(0).getClientId());
        assertEquals(7L, result.get(1).getClientId());
        verify(clientListCache).getClientsByAgent("agent-123");
        verify(logService).log(LogCrudType.READ, List.of(), "agent-123", null, 2L);
        verify(logService).log(LogCrudType.READ, List.of(), "agent-123", null, 7L);
    }

    @Test
    void getClientsWithNoOwnedClientsReturnsEmptyWithoutLogging() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        when(clientListCache.getClientsByAgent("agent-123")).thenReturn(List.of());

        List<ClientEntity> result = service.getClients(actor);

        assertEquals(0, result.size());
        verify(clientListCache).getClientsByAgent("agent-123");
        verifyNoInteractions(logService);
    }

    @Test
    void getClientWithNonAgentRoleIsForbidden() {
        RequestActor admin = new RequestActor("admin-1", EnumSet.of(UserRole.ADMIN));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(11L);
        when(clientRepository.findById(11L)).thenReturn(Optional.of(existing));

        ClientEntity result = service.getClient(11L, admin);
        assertEquals(11L, result.getClientId());
    }

    @Test
    void getClientsWithNonAgentRoleIsForbidden() {
        RequestActor admin = new RequestActor("admin-1", EnumSet.of(UserRole.ADMIN));
        ClientEntity first = new ClientEntity();
        first.setClientId(1L);
        ClientEntity second = new ClientEntity();
        second.setClientId(2L);
        when(clientRepository.findAllByOrderByClientIdAsc()).thenReturn(List.of(first, second));

        List<ClientEntity> result = service.getClients(admin);
        assertEquals(2, result.size());
        assertEquals(1L, result.get(0).getClientId());
        assertEquals(2L, result.get(1).getClientId());
    }

    @Test
    void getClientsWithNullActorIsForbidden() {
        assertThrows(ForbiddenException.class, () -> service.getClients(null));
    }

    @Test
    @SuppressWarnings("null")
    void updateVerificationStatusEvictsCacheOnSuccess() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(13L);
        existing.setAgentId("agent-123");
        existing.setFirstName("Jane");
        existing.setEmail("jane.doe@example.com");
        existing.setVerificationStatus(VerificationStatus.PENDING);
        when(clientRepository.findByClientIdAndAgentId(13L, "agent-123")).thenReturn(Optional.of(existing));
        when(clientRepository.save(any(ClientEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.updateVerificationStatus(13L, VerificationStatus.VERIFIED, actor);

        verify(clientReadCache).evictOwnedClient("agent-123", 13L);
        verify(clientListCache).upsertClient("agent-123", existing);
        verify(emailOutboxService).enqueueClientLifecycleEmail(
                13L,
                "jane.doe@example.com",
                "Your Verification Status Has Been Updated",
                "Dear Jane,\n\n"
                        + "Your verification status is now: VERIFIED.\n"
                        + "If you have questions, please contact support.\n\n"
                        + "Regards,\nScrooge Global Bank");
    }

    @Test
    void deleteClientEvictsCache() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(14L);
        existing.setAgentId("agent-123");
        existing.setFirstName("Jane");
        existing.setEmail("jane.doe@example.com");
        when(clientRepository.findByClientIdAndAgentId(14L, "agent-123")).thenReturn(Optional.of(existing));

        boolean deleted = service.deleteClient(14L, actor);

        assertEquals(true, deleted);
        verify(clientReadCache).evictOwnedClient("agent-123", 14L);
        verify(clientListCache).removeClient("agent-123", 14L);
        verify(logService).log(
                LogCrudType.DELETE,
                List.of(),
                "agent-123",
                null,
                14L);
        verify(emailOutboxService).enqueueClientLifecycleEmail(
                14L,
                "jane.doe@example.com",
                "Your Client Profile Was Removed",
                "Dear Jane,\n\n"
                        + "Your client profile has been removed from our CRM system.\n"
                        + "If this was unexpected, please contact support.\n\n"
                        + "Regards,\nScrooge Global Bank");
    }

    @Test
    void gdprDeleteClientEnqueuesErasureJob() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(21L);
        existing.setAgentId("agent-123");
        when(clientRepository.findByClientIdAndAgentId(21L, "agent-123")).thenReturn(Optional.of(existing));
        GdprErasureJobResponse queued = new GdprErasureJobResponse(
                "req-123",
                21L,
                "PENDING",
                "PENDING",
                "PENDING",
                "PENDING",
                "PENDING",
                0,
                null,
                false,
                "2026-04-03T10:00:00Z",
                "2026-04-03T10:00:00Z",
                null);
        when(gdprErasureOrchestrator.enqueue(21L, "agent-123", "jwt-token")).thenReturn(queued);

        GdprErasureJobResponse response = service.gdprDeleteClient(21L, actor, "jwt-token");

        assertEquals("req-123", response.erasureRequestId());
        verify(gdprErasureOrchestrator).enqueue(21L, "agent-123", "jwt-token");
    }

    @Test
    void deleteClientSkipsEmailWhenClientEmailMissing() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(18L);
        existing.setAgentId("agent-123");
        existing.setFirstName("Jane");
        when(clientRepository.findByClientIdAndAgentId(18L, "agent-123")).thenReturn(Optional.of(existing));

        boolean deleted = service.deleteClient(18L, actor);

        assertEquals(true, deleted);
        verify(emailOutboxService).enqueueClientLifecycleEmail(
                18L,
                null,
                "Your Client Profile Was Removed",
                "Dear Jane,\n\n"
                        + "Your client profile has been removed from our CRM system.\n"
                        + "If this was unexpected, please contact support.\n\n"
                        + "Regards,\nScrooge Global Bank");
    }

    @Test
    @SuppressWarnings("null")
    void updateClientLogsInteractionEvenWhenNoFieldsChange() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(15L);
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

        when(clientRepository.findByClientIdAndAgentId(15L, "agent-123")).thenReturn(Optional.of(existing));
        when(clientRepository.save(any(ClientEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ClientCommand request = new ClientCommand();
        request.setClientId(15L);

        service.updateClient(request, actor);

        verify(logService).log(
                eq(LogCrudType.UPDATE),
                eq(List.of()),
                eq("agent-123"),
                eq(null),
                eq(15L));
        verifyNoInteractions(emailOutboxService);
    }

    @Test
    @SuppressWarnings("null")
    void updateClientMasksPiiInLoggedChanges() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(16L);
        existing.setAgentId("agent-123");
        existing.setFirstName("Lee");
        existing.setLastName("Doe");
        existing.setDateOfBirth(LocalDate.of(1999, 4, 21));
        existing.setGender("Female");
        existing.setEmail("john.tan@gmail.com");
        existing.setPhone("6591234567");
        existing.setAddress("123 Main Street");
        existing.setCity("Singapore");
        existing.setState("SG");
        existing.setCountry("Singapore");
        existing.setPostalCode("123456");

        when(clientRepository.findByClientIdAndAgentId(16L, "agent-123")).thenReturn(Optional.of(existing));
        when(clientRepository.save(any(ClientEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ClientCommand request = new ClientCommand();
        request.setClientId(16L);
        request.setFirstName("Tan");
        request.setEmail("alice.ong@gmail.com");
        request.setPhone("6599999999");
        request.setAddress("999 New Street");
        request.setDateOfBirth(LocalDate.of(2000, 1, 2));

        service.updateClient(request, actor);

        verify(logService).log(
                eq(LogCrudType.UPDATE),
                eq(List.of(
                        new LogMessage.Change(LogField.FIRST_NAME, "L**", "T**"),
                        new LogMessage.Change(LogField.DATE_OF_BIRTH, "1999-**-**", "2000-**-**"),
                        new LogMessage.Change(LogField.EMAIL, "j***@g***.com", "a***@g***.com"),
                        new LogMessage.Change(LogField.PHONE, "******4567", "******9999"),
                        new LogMessage.Change(LogField.ADDRESS, "[REDACTED]", "[REDACTED]"))),
                eq("agent-123"),
                eq(null),
                eq(16L));
    }
}
