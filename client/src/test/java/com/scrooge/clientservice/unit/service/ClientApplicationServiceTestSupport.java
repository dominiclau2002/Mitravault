package com.scrooge.clientservice.unit.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.repository.ClientRepository;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.UserRole;
import com.scrooge.clientservice.service.ClientApplicationService;
import com.scrooge.clientservice.service.ClientCommand;
import com.scrooge.clientservice.service.LogService;
import com.scrooge.clientservice.service.OwnershipGuard;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Objects;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mock;

abstract class ClientApplicationServiceTestSupport {

    @Mock
    protected ClientRepository clientRepository;

    @Mock
    protected LogService logService;

    protected ClientApplicationService service;

    @BeforeEach
    void setUpService() {
        service = new ClientApplicationService(clientRepository, new OwnershipGuard(), logService);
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
        when(clientRepository.saveAndFlush(any(ClientEntity.class))).thenAnswer(invocation -> {
            ClientEntity entity = Objects.requireNonNull(
                    invocation.getArgument(0, ClientEntity.class), "saved entity");
            entity.setClientId(id);
            return entity;
        });
    }
}
