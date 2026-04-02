package com.scrooge.clientservice.unit.service;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import org.mockito.Mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;

import com.scrooge.clientservice.entity.ClientAgentAssignmentHistoryEntity;
import com.scrooge.clientservice.entity.LogCrudType;
import com.scrooge.clientservice.repository.ClientAgentAssignmentHistoryRepository;
import com.scrooge.clientservice.repository.ClientRepository;
import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.service.AgentDisabledReassignmentEvent;
import com.scrooge.clientservice.service.ClientListCache;
import com.scrooge.clientservice.service.ClientReadCache;
import com.scrooge.clientservice.service.ClientReassignmentService;
import com.scrooge.clientservice.service.EmailNotificationPublisher;
import com.scrooge.clientservice.service.EmailOutboxService;
import com.scrooge.clientservice.service.LogField;
import com.scrooge.clientservice.service.LogMessage;
import com.scrooge.clientservice.service.LogService;

@ExtendWith(MockitoExtension.class)
class ClientReassignmentServiceTest {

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

    @Test
    void distributesToLeastLoadedTargetsAndPersistsHistory() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-1", "agent-disabled", List.of("agent-B", "agent-A"), null, "admin-1", "agent_disabled", null);
        ClientEntity c1 = client(1L, "agent-disabled");
        ClientEntity c2 = client(2L, "agent-disabled");
        ClientEntity c3 = client(3L, "agent-disabled");
        c1.setFirstName("Jane");
        c2.setFirstName("John");
        c3.setFirstName("Mary");
        c1.setEmail("c1@example.com");
        c2.setEmail("c2@example.com");
        c3.setEmail("c3@example.com");

        when(clientRepository.findByAgentId("agent-disabled")).thenReturn(List.of(c1, c2, c3));
        when(clientRepository.countByAgentId("agent-A")).thenReturn(10L);
        when(clientRepository.countByAgentId("agent-B")).thenReturn(12L);

        int reassigned = service.reassign(event);

        assertEquals(3, reassigned);
        assertEquals("agent-A", c1.getAgentId());
        assertEquals("agent-A", c2.getAgentId());
        assertEquals("agent-B", c3.getAgentId());
        verify(clientRepository).saveAll(List.of(c1, c2, c3));
        verify(assignmentHistoryRepository, times(3)).closeOpenAssignment(anyLong(), any());
        verify(assignmentHistoryRepository, times(3)).save(any(ClientAgentAssignmentHistoryEntity.class));
        verify(clientListCache, times(3)).removeClient(eq("agent-disabled"), anyLong());
        verify(clientListCache, times(2)).upsertClient(eq("agent-A"), any(ClientEntity.class));
        verify(clientListCache, times(1)).upsertClient(eq("agent-B"), any(ClientEntity.class));
        ArgumentCaptor<List<LogMessage.Change>> changesCaptor = ArgumentCaptor.forClass(List.class);
        verify(logService, times(3)).log(eq(LogCrudType.UPDATE), changesCaptor.capture(), anyString(), eq("admin-1"), anyLong());
        long toAgentACount = changesCaptor.getAllValues().stream()
                .filter(changes -> changes.equals(List.of(new LogMessage.Change(LogField.AGENT_ID, "agent-disabled", "agent-A"))))
                .count();
        long toAgentBCount = changesCaptor.getAllValues().stream()
                .filter(changes -> changes.equals(List.of(new LogMessage.Change(LogField.AGENT_ID, "agent-disabled", "agent-B"))))
                .count();
        assertEquals(2L, toAgentACount);
        assertEquals(1L, toAgentBCount);
        verify(emailOutboxService, times(3)).enqueueClientLifecycleEmail(anyLong(), any(), any(), any());
    }

    @Test
    void invalidPayloadWithoutTargetsThrows() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-3", "agent-disabled", List.of(), null, "admin-1", "agent_disabled", null);

        IllegalArgumentException ex = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> service.reassign(event));

        assertEquals("replacementAgentIds must not be empty", ex.getMessage());
    }

    @Test
    void sendsAgentSummaryNotificationsViaOutboxWhenAgentEmailsProvided() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-summary",
                "agent-disabled",
                List.of("agent-A"),
                java.util.Map.of("agent-A", "agent.a@example.com"),
                "admin-1",
                "agent_disabled",
                null);
        ClientEntity c1 = client(51L, "agent-disabled");
        c1.setFirstName("Jane");
        c1.setEmail("jane.doe@example.com");
        when(clientRepository.findByAgentId("agent-disabled")).thenReturn(List.of(c1));
        when(clientRepository.countByAgentId("agent-A")).thenReturn(0L);

        int reassigned = service.reassign(event);

        assertEquals(1, reassigned);
        verify(emailOutboxService).enqueueClientLifecycleEmail(
                eq(null),
                eq("agent.a@example.com"),
                eq("New Clients Assigned to You"),
                org.mockito.ArgumentMatchers.contains("assigned 1 new client"));
        verify(emailOutboxService).enqueueClientLifecycleEmail(
                eq(51L),
                eq("jane.doe@example.com"),
                eq("Your CRM Agent Has Been Updated"),
                org.mockito.ArgumentMatchers.contains("assigned CRM agent has been updated"));
    }

    @Test
    void recordsHistoryWithSourceEventId() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-4", "agent-disabled", List.of("agent-A"), null, "admin-1", "agent_disabled", null);
        ClientEntity c1 = client(101L, "agent-disabled");
        when(clientRepository.findByAgentId("agent-disabled")).thenReturn(List.of(c1));
        when(clientRepository.countByAgentId("agent-A")).thenReturn(0L);

        service.reassign(event);

        ArgumentCaptor<ClientAgentAssignmentHistoryEntity> captor =
                ArgumentCaptor.forClass(ClientAgentAssignmentHistoryEntity.class);
        verify(assignmentHistoryRepository).save(captor.capture());
        assertEquals("evt-4", captor.getValue().getSourceEventId());
        assertEquals("agent_disabled", captor.getValue().getChangeReason());
        assertEquals("admin-1", captor.getValue().getChangedBy());
    }

    @Test
    void nullEventThrows() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> service.reassign(null));
        assertEquals("event is required", ex.getMessage());
    }

    @Test
    void blankEventIdThrows() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "  ", "agent-disabled", List.of("agent-A"), null, "admin-1", "agent_disabled", null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> service.reassign(event));
        assertEquals("eventId is required", ex.getMessage());
    }

    @Test
    void blankDisabledAgentThrows() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-x", "  ", List.of("agent-A"), null, "admin-1", "agent_disabled", null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> service.reassign(event));
        assertEquals("disabledAgentId is required", ex.getMessage());
    }

    @Test
    void targetsContainingDisabledAgentThrows() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-x", "agent-disabled", List.of("agent-A", " agent-disabled "), null, "admin-1", "agent_disabled", null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> service.reassign(event));
        assertEquals("replacementAgentIds must not include disabledAgentId", ex.getMessage());
    }

    @Test
    void allBlankTargetsThrowValidationError() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-x", "agent-disabled", List.of(" ", "", "\t"), null, "admin-1", "agent_disabled", null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> service.reassign(event));
        assertEquals("replacementAgentIds must contain at least one non-blank value", ex.getMessage());
    }

    @Test
    void noClientsToReassignReturnsZeroAndSkipsWrites() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-empty", "agent-disabled", List.of("agent-A"), null, "admin-1", "agent_disabled", null);
        when(clientRepository.findByAgentId("agent-disabled")).thenReturn(List.of());
        when(clientRepository.countByAgentId("agent-A")).thenReturn(2L);

        int reassigned = service.reassign(event);

        assertEquals(0, reassigned);
        verify(clientRepository).saveAll(List.of());
        verify(assignmentHistoryRepository, never()).save(any());
        verify(logService, never()).log(any(), any(), any(), any(), anyLong());
        verify(clientReadCache, never()).evictOwnedClient(any(), anyLong());
        verify(clientListCache, never()).removeClient(anyString(), anyLong());
        verify(clientListCache, never()).upsertClient(anyString(), any());
    }

    @Test
    void trimsAndDeduplicatesTargetsBeforeDistribution() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-norm", "agent-disabled", List.of(" agent-B ", "agent-A", "agent-A"), null, "admin-1", "agent_disabled", null);
        ClientEntity c1 = client(1L, "agent-disabled");
        ClientEntity c2 = client(2L, "agent-disabled");
        when(clientRepository.findByAgentId("agent-disabled")).thenReturn(List.of(c1, c2));
        when(clientRepository.countByAgentId("agent-A")).thenReturn(5L);
        when(clientRepository.countByAgentId("agent-B")).thenReturn(5L);

        int reassigned = service.reassign(event);

        assertEquals(2, reassigned);
        // Tie is resolved by deterministic agent id ordering, so A then B.
        assertEquals("agent-A", c1.getAgentId());
        assertEquals("agent-B", c2.getAgentId());
    }

    @Test
    void blankReasonAndChangedByUseDefaults() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-defaults", "agent-disabled", List.of("agent-A"), null, "  ", "  ", null);
        ClientEntity c1 = client(1L, "agent-disabled");
        when(clientRepository.findByAgentId("agent-disabled")).thenReturn(List.of(c1));
        when(clientRepository.countByAgentId("agent-A")).thenReturn(0L);

        service.reassign(event);

        ArgumentCaptor<ClientAgentAssignmentHistoryEntity> captor =
                ArgumentCaptor.forClass(ClientAgentAssignmentHistoryEntity.class);
        verify(assignmentHistoryRepository).save(captor.capture());
        assertEquals("user-service", captor.getValue().getChangedBy());
        assertEquals("agent_disabled", captor.getValue().getChangeReason());
        verify(logService).log(eq(LogCrudType.UPDATE), any(), eq("agent-A"), eq("user-service"), eq(1L));
    }

    @Test
    void nullAndBlankTargetsAreIgnoredWhenThereIsAtLeastOneValidTarget() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-mixed-targets",
                "agent-disabled",
                Arrays.asList(null, " ", "agent-A", "\t", "agent-A"),
                null,
                "admin-1",
                "agent_disabled",
                null);
        ClientEntity c1 = client(1L, "agent-disabled");
        when(clientRepository.findByAgentId("agent-disabled")).thenReturn(List.of(c1));
        when(clientRepository.countByAgentId("agent-A")).thenReturn(3L);

        int reassigned = service.reassign(event);

        assertEquals(1, reassigned);
        assertEquals("agent-A", c1.getAgentId());
    }

    @Test
    void nonBlankReasonAndChangedByAreTrimmedNotDefaulted() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-trim-meta", "agent-disabled", List.of("agent-A"), null, "  admin-9  ", "  manual_transfer  ", null);
        ClientEntity c1 = client(1L, "agent-disabled");
        when(clientRepository.findByAgentId("agent-disabled")).thenReturn(List.of(c1));
        when(clientRepository.countByAgentId("agent-A")).thenReturn(0L);

        service.reassign(event);

        ArgumentCaptor<ClientAgentAssignmentHistoryEntity> captor =
                ArgumentCaptor.forClass(ClientAgentAssignmentHistoryEntity.class);
        verify(assignmentHistoryRepository).save(captor.capture());
        assertEquals("admin-9", captor.getValue().getChangedBy());
        assertEquals("manual_transfer", captor.getValue().getChangeReason());
        verify(logService).log(eq(LogCrudType.UPDATE), any(), eq("agent-A"), eq("admin-9"), eq(1L));
    }

    @Test
    void countLookupRunsOncePerUniqueSanitizedTarget() {
        AgentDisabledReassignmentEvent event = new AgentDisabledReassignmentEvent(
                "evt-unique-targets",
                "agent-disabled",
                Arrays.asList(" agent-B ", "agent-A", null, "agent-A", " "),
                null,
                "admin-1",
                "agent_disabled",
                null);
        ClientEntity c1 = client(1L, "agent-disabled");
        when(clientRepository.findByAgentId("agent-disabled")).thenReturn(List.of(c1));
        when(clientRepository.countByAgentId("agent-A")).thenReturn(5L);
        when(clientRepository.countByAgentId("agent-B")).thenReturn(6L);

        service.reassign(event);

        verify(clientRepository, times(1)).countByAgentId("agent-A");
        verify(clientRepository, times(1)).countByAgentId("agent-B");
    }

    private static ClientEntity client(Long id, String agentId) {
        ClientEntity entity = new ClientEntity();
        entity.setClientId(id);
        entity.setAgentId(agentId);
        return entity;
    }
}
