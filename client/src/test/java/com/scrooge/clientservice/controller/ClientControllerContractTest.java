package com.scrooge.clientservice.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.api.ClientWriteRequest;
import com.scrooge.clientservice.api.IdResponse;
import com.scrooge.clientservice.security.UserRole;
import com.scrooge.clientservice.service.ClientApplicationService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Contract test for REST client controller response shape.
 */
@ExtendWith(MockitoExtension.class)
class ClientControllerContractTest {

    @Mock
    private ClientApplicationService service;

    @Test
    void createClientReturnsCreatedIdResponse() {
        ClientController controller = new ClientController(service);
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("sub", "agent-1")
                .claim("cognito:groups", List.of(UserRole.AGENT.name()))
                .build();
        JwtAuthenticationToken auth = new JwtAuthenticationToken(jwt);

        ClientWriteRequest request = new ClientWriteRequest();
        request.setFirstName("Amy");
        request.setLastName("Ng");
        when(service.createClient(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(99L);

        IdResponse response = controller.createClient(request, auth).getBody();
        assertEquals(99L, response.clientId());
    }
}

