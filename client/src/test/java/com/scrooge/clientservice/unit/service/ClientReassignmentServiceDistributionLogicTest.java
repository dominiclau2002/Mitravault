package com.scrooge.clientservice.unit.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;

import com.scrooge.clientservice.repository.ClientAgentAssignmentHistoryRepository;
import com.scrooge.clientservice.repository.ClientRepository;
import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.service.AgentDisabledReassignmentEvent;
import com.scrooge.clientservice.service.ClientListCache;
import com.scrooge.clientservice.service.ClientReadCache;
import com.scrooge.clientservice.service.ClientReassignmentService;
import com.scrooge.clientservice.service.EmailNotificationPublisher;
import com.scrooge.clientservice.service.EmailOutboxService;
import com.scrooge.clientservice.service.LogService;

/**
 * Scenario matrix for reassignment distribution behavior.
 *
 * Focuses on allocation logic across diverse load/topology setups.
 */
@ExtendWith(MockitoExtension.class)
class ClientReassignmentServiceDistributionLogicTest {

    @Mock
    private ClientRepository clientRepository;

    @Mock
    private ClientAgentAssignmentHistoryRepository assignmentHistoryRepository;

    @Mock
    private LogService logService;

    @Mock
    private ClientReadCache clientReadCache;

    @Mock
    private ClientListCache clientListCache;

    @Mock
    private EmailNotificationPublisher emailPublisher;

    @Mock
    private EmailOutboxService emailOutboxService;

    private ClientReassignmentService service;

    @BeforeEach
    void setUp() {
        service = new ClientReassignmentService(
                clientRepository,
                assignmentHistoryRepository,
                logService,
                clientReadCache,
                clientListCache,
                emailPublisher,
                emailOutboxService);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("distributionScenarios")
    void distributesAccordingToCurrentLoads(
            String scenario,
            List<String> replacementTargets,
            Map<String, Long> initialLoads,
            List<Long> sourceClientIds,
            Map<Long, String> expectedAssignmentsByClientId) {
        List<ClientEntity> sourceClients = new ArrayList<>();
        for (Long clientId : sourceClientIds) {
            sourceClients.add(client(clientId, "agent-disabled"));
        }

        when(clientRepository.findByAgentId("agent-disabled")).thenReturn(sourceClients);
        for (Map.Entry<String, Long> entry : initialLoads.entrySet()) {
            when(clientRepository.countByAgentId(entry.getKey())).thenReturn(entry.getValue());
        }

        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-" + scenario,
                "agent-disabled",
                replacementTargets,
                null,
                "admin-1",
                "agent_disabled",
                null);

        int reassigned = service.reassign(event);

        assertEquals(sourceClientIds.size(), reassigned);
        Map<Long, String> actual = sourceClients.stream()
                .sorted(Comparator.comparing(ClientEntity::getClientId))
                .collect(LinkedHashMap::new, (map, c) -> map.put(c.getClientId(), c.getAgentId()), LinkedHashMap::putAll);
        assertEquals(expectedAssignmentsByClientId, actual);
    }

    private static Stream<Arguments> distributionScenarios() {
        return Stream.of(
                Arguments.of(
                        "equal_load_two_targets_balanced_by_tie_break",
                        List.of("agent-B", "agent-A"),
                        Map.of("agent-A", 5L, "agent-B", 5L),
                        List.of(1L, 2L, 3L, 4L),
                        linkedMapOf(
                                1L, "agent-A",
                                2L, "agent-B",
                                3L, "agent-A",
                                4L, "agent-B")),
                Arguments.of(
                        "skewed_three_targets_fill_least_loaded_first",
                        List.of("agent-C", "agent-B", "agent-A"),
                        Map.of("agent-A", 0L, "agent-B", 5L, "agent-C", 10L),
                        List.of(1L, 2L, 3L, 4L, 5L, 6L),
                        linkedMapOf(
                                1L, "agent-A",
                                2L, "agent-A",
                                3L, "agent-A",
                                4L, "agent-A",
                                5L, "agent-A",
                                6L, "agent-B")),
                Arguments.of(
                        "single_target_assigns_all_clients_to_same_agent",
                        List.of("agent-A"),
                        Map.of("agent-A", 7L),
                        List.of(1L, 2L, 3L),
                        linkedMapOf(
                                1L, "agent-A",
                                2L, "agent-A",
                                3L, "agent-A")),
                Arguments.of(
                        "large_gap_then_transition_at_expected_point",
                        List.of("agent-A", "agent-B"),
                        Map.of("agent-A", 2L, "agent-B", 6L),
                        List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L),
                        linkedMapOf(
                                1L, "agent-A",
                                2L, "agent-A",
                                3L, "agent-A",
                                4L, "agent-A",
                                5L, "agent-B",
                                6L, "agent-A",
                                7L, "agent-B",
                                8L, "agent-A")),
                Arguments.of(
                        "clients_processed_in_client_id_order_for_stability",
                        List.of("agent-B", "agent-A"),
                        Map.of("agent-A", 0L, "agent-B", 0L),
                        List.of(30L, 10L, 20L),
                        linkedMapOf(
                                10L, "agent-A",
                                20L, "agent-B",
                                30L, "agent-A")),
                Arguments.of(
                        "target_sanitization_ignores_null_blank_and_duplicates",
                        Arrays.asList(" agent-B ", null, " ", "agent-A", "agent-A"),
                        Map.of("agent-A", 0L, "agent-B", 0L),
                        List.of(1L, 2L),
                        linkedMapOf(
                                1L, "agent-A",
                                2L, "agent-B"))
        );
    }

    private static LinkedHashMap<Long, String> linkedMapOf(Object... keyValues) {
        LinkedHashMap<Long, String> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((Long) keyValues[i], (String) keyValues[i + 1]);
        }
        return map;
    }

    private static ClientEntity client(Long id, String agentId) {
        ClientEntity entity = new ClientEntity();
        entity.setClientId(id);
        entity.setAgentId(agentId);
        return entity;
    }
}
