package com.scrooge.clientservice.service;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.repository.ClientRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Facade for client write operations.
 * Callers perform one write operation here and this class guarantees
 * the matching cache invalidation behavior.
 */
@Service
@RequiredArgsConstructor
public class ClientWriteService {

    private final ClientRepository clientRepository;
    private final ClientReadCache clientReadCache;
    private final ClientListCache clientListCache;

    public ClientEntity saveAndFlush(ClientEntity entity) {
        ClientEntity saved = clientRepository.saveAndFlush(entity);
        evictOwnedAndList(saved.getAgentId(), saved.getClientId());
        return saved;
    }

    public ClientEntity save(ClientEntity entity) {
        ClientEntity saved = clientRepository.save(entity);
        evictOwnedAndList(saved.getAgentId(), saved.getClientId());
        return saved;
    }

    public void delete(ClientEntity entity) {
        String agentId = entity == null ? null : entity.getAgentId();
        Long clientId = entity == null ? null : entity.getClientId();
        clientRepository.delete(entity);
        evictOwnedAndList(agentId, clientId);
    }

    public void deleteWithAssignmentHistory(Long clientId, String agentId) {
        clientRepository.deleteAssignmentHistoryByClientId(clientId);
        ClientEntity existing = clientRepository.findByClientIdAndAgentId(clientId, agentId).orElse(null);
        if (existing != null) {
            clientRepository.delete(existing);
        }
        evictOwnedAndList(agentId, clientId);
    }

    public void saveReassignments(List<ClientEntity> reassignedClients, String fromAgentId) {
        clientRepository.saveAll(reassignedClients);

        if (fromAgentId != null && !fromAgentId.isBlank()) {
            clientListCache.evictAgentList(fromAgentId);
        }

        Set<String> targetAgents = new HashSet<>();
        for (ClientEntity client : reassignedClients) {
            if (client == null) {
                continue;
            }
            if (fromAgentId != null && !fromAgentId.isBlank() && client.getClientId() != null) {
                clientReadCache.evictOwnedClient(fromAgentId, client.getClientId());
            }
            if (client.getAgentId() != null && !client.getAgentId().isBlank()) {
                targetAgents.add(client.getAgentId());
            }
        }
        for (String targetAgent : targetAgents) {
            clientListCache.evictAgentList(targetAgent);
        }
    }

    private void evictOwnedAndList(String agentId, Long clientId) {
        if (agentId != null && !agentId.isBlank() && clientId != null) {
            clientReadCache.evictOwnedClient(agentId, clientId);
        }
        if (agentId != null && !agentId.isBlank()) {
            clientListCache.evictAgentList(agentId);
        }
    }
}
