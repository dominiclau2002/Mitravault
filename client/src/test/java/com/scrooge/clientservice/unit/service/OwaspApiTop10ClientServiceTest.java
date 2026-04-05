package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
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
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OwaspApiTop10ClientServiceTest extends ClientApplicationServiceTestSupport {

    @Test
    void api1_bola_nonOwnerAgentGetsNotFound() {
        RequestActor actor = new RequestActor("agent-999", EnumSet.of(UserRole.AGENT));
        when(clientRepository.findByClientIdAndAgentId(55L, "agent-999")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.getClient(55L, actor));
    }

    @Test
    void api3_bopla_updateCannotMassAssignVerificationStatus() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(7L);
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
        existing.setVerificationStatus(VerificationStatus.PENDING);
        when(clientRepository.findByClientIdAndAgentId(7L, "agent-123")).thenReturn(Optional.of(existing));
        when(clientWriteService.save(eq(existing))).thenReturn(existing);

        ClientCommand command = new ClientCommand();
        command.setClientId(7L);
        command.setFirstName("Janet");
        service.updateClient(command, actor);

        assertEquals(VerificationStatus.PENDING, existing.getVerificationStatus());
    }

    @Test
    void api4_resourceConsumption_rejectsOverlongNamePayload() {
        ClientCommand request = validCreateCommand();
        request.setFirstName("A".repeat(51));

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void api5_functionLevelAuthz_adminCannotUseAgentOnlyClientRead() {
        RequestActor admin = new RequestActor("admin-1", EnumSet.of(UserRole.ADMIN));
        assertThrows(ForbiddenException.class, () -> service.getClients(admin));
    }

    @Test
    void api6_sensitiveBusinessFlow_invalidVerificationTransitionRejected() {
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
    void api7_ssrf_likeMarkupInAddressIsRejected() {
        ClientCommand request = validCreateCommand();
        request.setAddress("javascript:alert(1)");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void api10_unsafeApiConsumption_forwardsCallerJwtToExportDependency() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(42L);
        existing.setAgentId("agent-123");
        existing.setFirstName("Jane");
        when(clientRepository.findByClientIdAndAgentId(42L, "agent-123")).thenReturn(Optional.of(existing));
        when(gdprService.exportClientData(existing, "jwt-token-abc")).thenReturn(new byte[]{1, 2, 3});

        byte[] out = service.exportClient(42L, actor, "jwt-token-abc");

        assertEquals(3, out.length);
        verify(gdprService).exportClientData(existing, "jwt-token-abc");
    }
}

