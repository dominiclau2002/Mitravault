package com.scrooge.clientservice.repository;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.scrooge.clientservice.entity.ClientEntity;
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
}
