package com.scrooge.clientservice.endpoint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.RequestActorHolder;
import com.scrooge.clientservice.security.UserRole;
import com.scrooge.clientservice.service.ClientApplicationService;
import com.scrooge.clientservice.soap.Messages;
import java.util.EnumSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClientServiceEndpointContractTest {

    @Mock
    private ClientApplicationService service;

    @AfterEach
    void cleanup() {
        RequestActorHolder.clear();
    }

    @Test
    void createClientReturnsExpectedResponseShape() {
        ClientServiceEndpoint endpoint = new ClientServiceEndpoint(service);
        RequestActorHolder.set(new RequestActor("agent-1", EnumSet.of(UserRole.AGENT)));

        Messages.CreateClientRequest request = new Messages.CreateClientRequest();
        request.setFirstName("Amy");
        request.setLastName("Ng");
        when(service.createClient(request, RequestActorHolder.getRequired())).thenReturn(99L);

        Messages.CreateClientResponse response = endpoint.createClient(request);
        assertEquals(99L, response.getClientId());
    }
}
