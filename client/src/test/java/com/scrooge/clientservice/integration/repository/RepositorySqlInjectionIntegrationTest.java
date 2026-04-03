package com.scrooge.clientservice.integration.repository;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.repository.ClientRepository;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.TestPropertySource;

@DataJpaTest
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class RepositorySqlInjectionIntegrationTest {

    @Autowired
    private ClientRepository clientRepository;

    private Long existingClientId;

    @BeforeEach
    void seedData() {
        clientRepository.deleteAll();

        ClientEntity owned = newClient("agent-1", "Jane", "Doe");
        owned.setEmail("jane.doe@example.com");
        owned.setPhone("6591234567");
        existingClientId = clientRepository.saveAndFlush(owned).getClientId();

        ClientEntity other = newClient("agent-2", "John", "Smith");
        other.setEmail("john.smith@example.com");
        other.setPhone("6588889999");
        clientRepository.saveAndFlush(other);
    }

    @ParameterizedTest(name = "agent lookup treats payload as literal: {0}")
    @MethodSource("sqliPayloads")
    void findByAgentIdTreatsSqlInjectionPayloadAsLiteralString(String payload) {
        List<ClientEntity> result = assertDoesNotThrow(() -> clientRepository.findByAgentId(payload));
        assertTrue(result.isEmpty());
    }

    @ParameterizedTest(name = "ordered agent lookup treats payload as literal: {0}")
    @MethodSource("sqliPayloads")
    void findByAgentIdOrderByClientIdAscTreatsSqlInjectionPayloadAsLiteralString(String payload) {
        List<ClientEntity> result = assertDoesNotThrow(() -> clientRepository.findByAgentIdOrderByClientIdAsc(payload));
        assertTrue(result.isEmpty());
    }

    @ParameterizedTest(name = "email lookup treats payload as literal: {0}")
    @MethodSource("emailSqliPayloads")
    void existsByEmailIgnoreCaseTreatsSqlInjectionPayloadAsLiteralString(String payload) {
        boolean exists = assertDoesNotThrow(() -> clientRepository.existsByEmailIgnoreCase(payload));
        assertFalse(exists);
    }

    @ParameterizedTest(name = "phone lookup treats payload as literal: {0}")
    @MethodSource("phoneSqliPayloads")
    void existsByPhoneTreatsSqlInjectionPayloadAsLiteralString(String payload) {
        boolean exists = assertDoesNotThrow(() -> clientRepository.existsByPhone(payload));
        assertFalse(exists);
    }

    @ParameterizedTest(name = "phone+exclude lookup treats payload as literal: {0}")
    @MethodSource("phoneSqliPayloads")
    void existsByPhoneAndClientIdNotTreatsSqlInjectionPayloadAsLiteralString(String payload) {
        boolean exists = assertDoesNotThrow(
                () -> clientRepository.existsByPhoneAndClientIdNot(payload, existingClientId + 1));
        assertFalse(exists);
    }

    @Test
    void baselineLegitimateLookupsStillWork() {
        assertTrue(clientRepository.existsByEmailIgnoreCase("jane.doe@example.com"));
        assertTrue(clientRepository.existsByPhone("6591234567"));
        assertFalse(clientRepository.existsByPhoneAndClientIdNot("6591234567", existingClientId));
    }

    private static Stream<String> sqliPayloads() {
        return Stream.of(
                "agent-1' OR '1'='1",
                "' OR 1=1 --",
                "' OR 'x'='x' /*",
                "' UNION SELECT 'admin' --",
                "'; DROP TABLE client; --",
                "agent-1') OR ('1'='1");
    }

    private static Stream<String> emailSqliPayloads() {
        return Stream.of(
                "jane.doe@example.com' OR '1'='1",
                "jane.doe@example.com' OR 1=1 --",
                "' UNION SELECT email FROM client --",
                "admin@example.com'; DROP TABLE client; --",
                "' OR EXISTS(SELECT 1) --",
                "\" OR \"1\"=\"1");
    }

    private static Stream<String> phoneSqliPayloads() {
        return Stream.of(
                "6591234567' OR '1'='1",
                "6591234567' OR 1=1 --",
                "0' UNION SELECT 1 --",
                "'; DROP TABLE client; --",
                "' OR EXISTS(SELECT 1) --",
                "6591234567/**/OR/**/1=1");
    }

    private static ClientEntity newClient(String agentId, String firstName, String lastName) {
        ClientEntity client = new ClientEntity();
        client.setAgentId(agentId);
        client.setFirstName(firstName);
        client.setLastName(lastName);
        return client;
    }
}
