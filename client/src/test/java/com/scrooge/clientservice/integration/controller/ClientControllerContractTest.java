package com.scrooge.clientservice.integration.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.api.ClientResponse;
import com.scrooge.clientservice.api.ClientWriteRequest;
import com.scrooge.clientservice.api.DeleteResponse;
import com.scrooge.clientservice.api.GdprErasureJobResponse;
import com.scrooge.clientservice.api.IdResponse;
import com.scrooge.clientservice.api.UpdateVerificationStatusRequest;
import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.entity.VerificationStatus;
import com.scrooge.clientservice.fault.UnauthorizedException;
import com.scrooge.clientservice.security.UserRole;
import com.scrooge.clientservice.controller.ClientController;
import com.scrooge.clientservice.service.ClientApplicationService;
import com.scrooge.clientservice.service.ClientCommand;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Contract tests for REST controller request/response shape and JWT->actor mapping.
 */
@ExtendWith(MockitoExtension.class)
class ClientControllerContractTest {

    @Mock
    private ClientApplicationService service;

    @Test
    void createClientReturnsCreatedIdResponse() {
        ClientController controller = new ClientController(service);
        JwtAuthenticationToken auth = agentAuth();

        ClientWriteRequest request = new ClientWriteRequest();
        request.setFirstName("Amy");
        request.setLastName("Ng");
        when(service.createClient(any(), any())).thenReturn(99L);

        var response = controller.createClient(request, auth);
        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        IdResponse body = response.getBody();
        assertEquals(99L, body.clientId());
    }

    @Test
    void getClientReturnsMappedClientResponse() {
        ClientController controller = new ClientController(service);
        JwtAuthenticationToken auth = agentAuth();
        ClientEntity entity = entity(5L, VerificationStatus.PENDING);
        entity.setEmail("JANE.DOE@EXAMPLE.COM");
        when(service.getClient(eq(5L), any())).thenReturn(entity);

        ClientResponse response = controller.getClient(5L, auth);

        assertEquals(5L, response.getClientId());
        assertEquals("Jane", response.getFirstName());
        assertEquals("Doe", response.getLastName());
        assertEquals("jane.doe@example.com", response.getEmail());
        assertEquals("6591234567", response.getPhone());
        assertEquals(VerificationStatus.PENDING, response.getVerificationStatus());
    }

    @Test
    void getClientsReturnsMappedOwnedClientResponses() {
        ClientController controller = new ClientController(service);
        JwtAuthenticationToken auth = agentAuth();
        ClientEntity first = entity(3L, VerificationStatus.PENDING);
        first.setEmail("FIRST.CLIENT@EXAMPLE.COM");
        ClientEntity second = entity(9L, VerificationStatus.VERIFIED);
        second.setEmail("SECOND.CLIENT@EXAMPLE.COM");
        when(service.getClients(any())).thenReturn(List.of(first, second));

        List<ClientResponse> response = controller.getClients(auth);

        assertEquals(2, response.size());
        assertEquals(3L, response.get(0).getClientId());
        assertEquals("first.client@example.com", response.get(0).getEmail());
        assertEquals(VerificationStatus.PENDING, response.get(0).getVerificationStatus());
        assertEquals(9L, response.get(1).getClientId());
        assertEquals("second.client@example.com", response.get(1).getEmail());
        assertEquals(VerificationStatus.VERIFIED, response.get(1).getVerificationStatus());
    }

    @Test
    void getClientsReturnsEmptyListWhenServiceReturnsNoOwnedClients() {
        ClientController controller = new ClientController(service);
        JwtAuthenticationToken auth = agentAuth();
        when(service.getClients(any())).thenReturn(List.of());

        List<ClientResponse> response = controller.getClients(auth);

        assertEquals(0, response.size());
    }

    @Test
    void patchClientReturnsUpdatedIdAndUsesPathClientId() {
        ClientController controller = new ClientController(service);
        JwtAuthenticationToken auth = agentAuth();
        ClientWriteRequest request = new ClientWriteRequest();
        request.setFirstName("Janet");
        when(service.updateClient(any(), any())).thenReturn(7L);

        IdResponse response = controller.patchClient(7L, request, auth);
        assertEquals(7L, response.clientId());

        ArgumentCaptor<ClientCommand> captor = ArgumentCaptor.forClass(ClientCommand.class);
        verify(service).updateClient(captor.capture(), any());
        assertEquals(7L, captor.getValue().getClientId());
        assertEquals("Janet", captor.getValue().getFirstName());
    }

    @Test
    void putClientReturnsUpdatedIdAndUsesPathClientId() {
        ClientController controller = new ClientController(service);
        JwtAuthenticationToken auth = agentAuth();
        ClientWriteRequest request = new ClientWriteRequest();
        request.setLastName("Lim");
        when(service.updateClient(any(), any())).thenReturn(8L);

        IdResponse response = controller.putClient(8L, request, auth);
        assertEquals(8L, response.clientId());

        ArgumentCaptor<ClientCommand> captor = ArgumentCaptor.forClass(ClientCommand.class);
        verify(service).updateClient(captor.capture(), any());
        assertEquals(8L, captor.getValue().getClientId());
        assertEquals("Lim", captor.getValue().getLastName());
    }

    @Test
    void deleteClientReturnsDeletedTrue() {
        ClientController controller = new ClientController(service);
        JwtAuthenticationToken auth = agentAuth();
        when(service.deleteClient(eq(9L), any())).thenReturn(true);

        DeleteResponse response = controller.deleteClient(9L, auth);
        assertEquals(true, response.deleted());
    }

    @Test
    void updateVerificationStatusReturnsUpdatedClientResponse() {
        ClientController controller = new ClientController(service);
        JwtAuthenticationToken auth = agentAuth();
        UpdateVerificationStatusRequest request = new UpdateVerificationStatusRequest();
        request.setVerificationStatus(VerificationStatus.VERIFIED);
        when(service.updateVerificationStatus(eq(10L), eq(VerificationStatus.VERIFIED), any()))
                .thenReturn(entity(10L, VerificationStatus.VERIFIED));

        ClientResponse response = controller.updateVerificationStatus(10L, request, auth);
        assertEquals(10L, response.getClientId());
        assertEquals(VerificationStatus.VERIFIED, response.getVerificationStatus());
    }

    @Test
    void gdprDeleteClientReturnsAcceptedWithJobPayload() {
        ClientController controller = new ClientController(service);
        JwtAuthenticationToken auth = agentAuth();
        GdprErasureJobResponse queued = new GdprErasureJobResponse(
                "req-1", 10L, "PENDING", "PENDING", "PENDING", "PENDING", "PENDING",
                0, null, false, "2026-04-03T10:00:00Z", "2026-04-03T10:00:00Z", null);
        when(service.gdprDeleteClient(eq(10L), any(), any())).thenReturn(queued);

        var response = controller.gdprDeleteClient(10L, auth);

        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
        assertEquals("req-1", response.getBody().erasureRequestId());
    }

    @Test
    void createClientWithoutSubjectClaimThrowsUnauthorized() {
        ClientController controller = new ClientController(service);
        JwtAuthenticationToken auth = authWithoutSub();

        ClientWriteRequest request = new ClientWriteRequest();
        request.setFirstName("Amy");
        request.setLastName("Ng");

        assertThrows(UnauthorizedException.class, () -> controller.createClient(request, auth));
    }

    @Test
    void createClientWithoutRoleClaimThrowsUnauthorized() {
        ClientController controller = new ClientController(service);
        JwtAuthenticationToken auth = authWithoutGroups();

        ClientWriteRequest request = new ClientWriteRequest();
        request.setFirstName("Amy");
        request.setLastName("Ng");

        assertThrows(UnauthorizedException.class, () -> controller.createClient(request, auth));
    }

    @Test
    void createClientWithoutAuthenticationThrowsUnauthorized() {
        ClientController controller = new ClientController(service);
        ClientWriteRequest request = new ClientWriteRequest();
        request.setFirstName("Amy");
        request.setLastName("Ng");

        assertThrows(UnauthorizedException.class, () -> controller.createClient(request, null));
    }

    @Test
    void getClientWithoutSubjectClaimThrowsUnauthorized() {
        ClientController controller = new ClientController(service);
        assertThrows(UnauthorizedException.class, () -> controller.getClient(1L, authWithoutSub()));
    }

    @Test
    void getClientWithoutRoleClaimThrowsUnauthorized() {
        ClientController controller = new ClientController(service);
        assertThrows(UnauthorizedException.class, () -> controller.getClient(1L, authWithoutGroups()));
    }

    @Test
    void getClientsWithoutSubjectClaimThrowsUnauthorized() {
        ClientController controller = new ClientController(service);
        assertThrows(UnauthorizedException.class, () -> controller.getClients(authWithoutSub()));
    }

    @Test
    void getClientsWithoutRoleClaimThrowsUnauthorized() {
        ClientController controller = new ClientController(service);
        assertThrows(UnauthorizedException.class, () -> controller.getClients(authWithoutGroups()));
        verify(service, never()).getClients(any());
    }

    @Test
    void getClientsWithoutAuthenticationThrowsUnauthorized() {
        ClientController controller = new ClientController(service);
        assertThrows(UnauthorizedException.class, () -> controller.getClients(null));
        verify(service, never()).getClients(any());
    }

    @Test
    void patchClientWithoutRoleClaimThrowsUnauthorized() {
        ClientController controller = new ClientController(service);
        ClientWriteRequest request = new ClientWriteRequest();
        request.setFirstName("Amy");
        assertThrows(UnauthorizedException.class, () -> controller.patchClient(1L, request, authWithoutGroups()));
    }

    @Test
    void putClientWithoutSubjectClaimThrowsUnauthorized() {
        ClientController controller = new ClientController(service);
        ClientWriteRequest request = new ClientWriteRequest();
        request.setLastName("Ng");
        assertThrows(UnauthorizedException.class, () -> controller.putClient(1L, request, authWithoutSub()));
    }

    @Test
    void deleteClientWithoutRoleClaimThrowsUnauthorized() {
        ClientController controller = new ClientController(service);
        assertThrows(UnauthorizedException.class, () -> controller.deleteClient(1L, authWithoutGroups()));
    }

    @Test
    void verifyClientWithoutSubjectClaimThrowsUnauthorized() {
        ClientController controller = new ClientController(service);
        UpdateVerificationStatusRequest request = new UpdateVerificationStatusRequest();
        request.setVerificationStatus(VerificationStatus.VERIFIED);
        assertThrows(UnauthorizedException.class,
                () -> controller.updateVerificationStatus(1L, request, authWithoutSub()));
    }

    private static JwtAuthenticationToken agentAuth() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("sub", "agent-1")
                .claim("cognito:groups", List.of(UserRole.AGENT.name()))
                .build();
        return new JwtAuthenticationToken(jwt);
    }

    private static JwtAuthenticationToken authWithoutSub() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("cognito:groups", List.of(UserRole.AGENT.name()))
                .build();
        return new JwtAuthenticationToken(jwt);
    }

    private static JwtAuthenticationToken authWithoutGroups() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("sub", "agent-1")
                .build();
        return new JwtAuthenticationToken(jwt);
    }

    private static ClientEntity entity(Long id, VerificationStatus status) {
        ClientEntity entity = new ClientEntity();
        entity.setClientId(id);
        entity.setAgentId("agent-1");
        entity.setFirstName("Jane");
        entity.setLastName("Doe");
        entity.setDateOfBirth(LocalDate.of(1995, 2, 10));
        entity.setGender("Female");
        entity.setEmail("jane.doe@example.com");
        entity.setPhone("6591234567");
        entity.setAddress("1 Market Street");
        entity.setCity("Singapore");
        entity.setState("Central");
        entity.setCountry("Singapore");
        entity.setPostalCode("048946");
        entity.setVerificationStatus(status);
        return entity;
    }
}
