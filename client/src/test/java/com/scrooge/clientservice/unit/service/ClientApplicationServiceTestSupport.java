package com.scrooge.clientservice.unit.service;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Objects;

import org.junit.jupiter.api.BeforeEach;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import org.mockito.Mock;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.fault.NotFoundException;
import com.scrooge.clientservice.repository.ClientRepository;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.UserRole;
import com.scrooge.clientservice.service.ClientApplicationService;
import com.scrooge.clientservice.service.ClientCommand;
import com.scrooge.clientservice.service.GdprErasureOrchestrator;
import com.scrooge.clientservice.service.ClientListCache;
import com.scrooge.clientservice.service.ClientReadCache;
import com.scrooge.clientservice.service.ClientWriteService;
import com.scrooge.clientservice.service.EmailOutboxService;
import com.scrooge.clientservice.service.GdprService;
import com.scrooge.clientservice.service.LogService;
import com.scrooge.clientservice.service.OwnershipGuard;

abstract class ClientApplicationServiceTestSupport {

    @Mock
    protected ClientRepository clientRepository;

    @Mock
    protected LogService logService;

    @Mock
    protected ClientReadCache clientReadCache;

    @Mock
    protected ClientListCache clientListCache;

    @Mock
    protected ClientWriteService clientWriteService;

    @Mock
    protected EmailOutboxService emailOutboxService;

    @Mock
    protected GdprService gdprService;

    @Mock
    protected GdprErasureOrchestrator gdprErasureOrchestrator;

    protected ClientApplicationService service;

    @BeforeEach
    void setUpService() {
        service = new ClientApplicationService(
                clientRepository,
                new OwnershipGuard(),
                logService,
                clientReadCache,
                clientListCache,
                clientWriteService,
                emailOutboxService,
                gdprService,
                gdprErasureOrchestrator);
        lenient().when(clientReadCache.getOwnedClient(anyString(), anyLong())).thenAnswer(invocation -> {
            String agentId = invocation.getArgument(0, String.class);
            Long clientId = invocation.getArgument(1, Long.class);
            return clientRepository.findByClientIdAndAgentId(clientId, agentId)
                    .orElseThrow(() -> new NotFoundException("Client not found"));
        });
        lenient().when(clientListCache.getClientsByAgent(anyString())).thenAnswer(invocation -> {
            String agentId = invocation.getArgument(0, String.class);
            return clientRepository.findByAgentIdOrderByClientIdAsc(agentId);
        });
    }

    protected RequestActor agentActor() {
        return new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
    }

    protected ClientCommand validCreateCommand() {
        ClientCommand request = new ClientCommand();
        request.setFirstName("Jane");
        request.setLastName("Doe");
        request.setDateOfBirth(LocalDate.now().minusYears(30));
        request.setGender("Female");
        request.setEmail("jane.doe@example.com");
        request.setPhone("6591234567");
        request.setAddress("123 Main Street");
        request.setCity("Singapore");
        request.setState("SG");
        request.setCountry("SG");
        request.setPostalCode("123456");
        return request;
    }

    @SuppressWarnings("null")
    protected void stubSaveAndAssignId(Long id) {
        when(clientWriteService.saveAndFlush(any(ClientEntity.class))).thenAnswer(invocation -> {
            ClientEntity entity = Objects.requireNonNull(
                    invocation.getArgument(0, ClientEntity.class), "saved entity");
            entity.setClientId(id);
            return entity;
        });
    }
}
