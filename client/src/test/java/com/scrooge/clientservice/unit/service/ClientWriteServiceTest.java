package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.repository.ClientRepository;
import com.scrooge.clientservice.service.ClientListCache;
import com.scrooge.clientservice.service.ClientReadCache;
import com.scrooge.clientservice.service.ClientWriteService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClientWriteServiceTest {

    @Mock
    private ClientRepository clientRepository;
    @Mock
    private ClientReadCache clientReadCache;
    @Mock
    private ClientListCache clientListCache;

    private ClientWriteService service;

    @BeforeEach
    void setUp() {
        service = new ClientWriteService(clientRepository, clientReadCache, clientListCache);
    }

    @Test
    void saveAndFlushEvictsOwnedAndListCaches() {
        ClientEntity entity = client(11L, "agent-1");
        when(clientRepository.saveAndFlush(entity)).thenReturn(entity);

        ClientEntity saved = service.saveAndFlush(entity);

        assertEquals(11L, saved.getClientId());
        verify(clientReadCache).evictOwnedClient("agent-1", 11L);
        verify(clientListCache).evictAgentList("agent-1");
    }

    @Test
    void deleteWithAssignmentHistoryDeletesAndEvicts() {
        ClientEntity existing = client(12L, "agent-2");
        when(clientRepository.findByClientIdAndAgentId(12L, "agent-2")).thenReturn(Optional.of(existing));

        service.deleteWithAssignmentHistory(12L, "agent-2");

        verify(clientRepository).deleteAssignmentHistoryByClientId(12L);
        verify(clientRepository).delete(existing);
        verify(clientReadCache).evictOwnedClient("agent-2", 12L);
        verify(clientListCache).evictAgentList("agent-2");
    }

    @Test
    void saveReassignmentsEvictsFromAndTargetListsAndFromOwnedReads() {
        ClientEntity first = client(1L, "agent-A");
        ClientEntity second = client(2L, "agent-B");

        service.saveReassignments(List.of(first, second), "agent-disabled");

        verify(clientRepository).saveAll(List.of(first, second));
        verify(clientReadCache).evictOwnedClient("agent-disabled", 1L);
        verify(clientReadCache).evictOwnedClient("agent-disabled", 2L);
        verify(clientListCache).evictAgentList("agent-disabled");
        verify(clientListCache, times(1)).evictAgentList("agent-A");
        verify(clientListCache, times(1)).evictAgentList("agent-B");
    }

    @Test
    void saveSkipsOwnedEvictionWhenClientIdMissing() {
        ClientEntity entity = client(null, "agent-3");
        when(clientRepository.save(entity)).thenReturn(entity);

        service.save(entity);

        verify(clientReadCache, never()).evictOwnedClient(any(), any());
        verify(clientListCache).evictAgentList("agent-3");
    }

    private static ClientEntity client(Long clientId, String agentId) {
        ClientEntity entity = new ClientEntity();
        entity.setClientId(clientId);
        entity.setAgentId(agentId);
        return entity;
    }
}
