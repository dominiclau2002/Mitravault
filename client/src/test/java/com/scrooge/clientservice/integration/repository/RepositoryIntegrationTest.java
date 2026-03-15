package com.scrooge.clientservice.integration.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.repository.ClientRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.TestPropertySource;

@DataJpaTest
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class RepositoryIntegrationTest {

    @Autowired
    private ClientRepository clientRepository;

    @Test
    void persistsClientWithAgentOwnership() {
        ClientEntity client = new ClientEntity();
        client.setAgentId("agent-1");
        client.setFirstName("Test");
        client.setLastName("Client");
        client = clientRepository.save(client);
        assertNotNull(client.getClientId());
    }

    @Test
    void rejectsClientWithoutAgentId() {
        ClientEntity client = new ClientEntity();
        client.setFirstName("No");
        client.setLastName("Owner");
        assertThrows(DataIntegrityViolationException.class, () -> clientRepository.saveAndFlush(client));
    }

    @Test
    void findByClientIdAndAgentIdReturnsOwnedClient() {
        ClientEntity saved = clientRepository.saveAndFlush(newClient("agent-7", "Amy", "Wong"));

        Optional<ClientEntity> found = clientRepository.findByClientIdAndAgentId(saved.getClientId(), "agent-7");

        assertTrue(found.isPresent());
        assertEquals(saved.getClientId(), found.get().getClientId());
    }

    @Test
    void findByClientIdAndAgentIdEmptyForDifferentOwner() {
        ClientEntity saved = clientRepository.saveAndFlush(newClient("agent-7", "Amy", "Wong"));

        Optional<ClientEntity> found = clientRepository.findByClientIdAndAgentId(saved.getClientId(), "agent-8");

        assertTrue(found.isEmpty());
    }

    @Test
    void existsByEmailIgnoreCaseMatchesRegardlessOfCase() {
        ClientEntity client = newClient("agent-1", "Jane", "Doe");
        client.setEmail("Jane.Doe@Example.com");
        clientRepository.saveAndFlush(client);

        assertTrue(clientRepository.existsByEmailIgnoreCase("jane.doe@example.com"));
        assertTrue(clientRepository.existsByEmailIgnoreCase("JANE.DOE@EXAMPLE.COM"));
        assertFalse(clientRepository.existsByEmailIgnoreCase("missing@example.com"));
    }

    @Test
    void existsByEmailIgnoreCaseAndClientIdNotExcludesSameClientId() {
        ClientEntity client = newClient("agent-1", "Jane", "Doe");
        client.setEmail("jane.doe@example.com");
        ClientEntity saved = clientRepository.saveAndFlush(client);

        assertFalse(clientRepository.existsByEmailIgnoreCaseAndClientIdNot("jane.doe@example.com", saved.getClientId()));
        assertTrue(clientRepository.existsByEmailIgnoreCaseAndClientIdNot("jane.doe@example.com", saved.getClientId() + 1));
    }

    @Test
    void existsByPhoneAndClientIdNotExcludesSameClientId() {
        ClientEntity client = newClient("agent-1", "Jane", "Doe");
        client.setPhone("6591234567");
        ClientEntity saved = clientRepository.saveAndFlush(client);

        assertTrue(clientRepository.existsByPhone("6591234567"));
        assertFalse(clientRepository.existsByPhone("0000000000"));
        assertFalse(clientRepository.existsByPhoneAndClientIdNot("6591234567", saved.getClientId()));
        assertTrue(clientRepository.existsByPhoneAndClientIdNot("6591234567", saved.getClientId() + 1));
    }

    @Test
    void findByAgentIdOrderByClientIdAscReturnsOnlyOwnedClientsInAscendingOrder() {
        ClientEntity agentOneSecond = clientRepository.saveAndFlush(newClient("agent-1", "Beta", "Owner"));
        ClientEntity agentTwo = clientRepository.saveAndFlush(newClient("agent-2", "Other", "Owner"));
        ClientEntity agentOneFirst = clientRepository.saveAndFlush(newClient("agent-1", "Alpha", "Owner"));

        List<ClientEntity> owned = clientRepository.findByAgentIdOrderByClientIdAsc("agent-1");

        assertEquals(2, owned.size());
        assertEquals(agentOneSecond.getAgentId(), owned.get(0).getAgentId());
        assertEquals(agentOneFirst.getAgentId(), owned.get(1).getAgentId());
        assertTrue(owned.get(0).getClientId() < owned.get(1).getClientId());
        assertTrue(owned.stream().noneMatch(client -> client.getClientId().equals(agentTwo.getClientId())));
    }

    private static ClientEntity newClient(String agentId, String firstName, String lastName) {
        ClientEntity client = new ClientEntity();
        client.setAgentId(agentId);
        client.setFirstName(firstName);
        client.setLastName(lastName);
        return client;
    }
}
