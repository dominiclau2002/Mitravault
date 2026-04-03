package com.scrooge.clientservice.service;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.repository.ClientRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;

/**
 * Cache for agent-scoped client lists used by GET /api/v1/clients.
 * Write paths evict the list key; reads repopulate from the repository.
 */
@Component
@RequiredArgsConstructor
public class ClientListCache {
    public static final String AGENT_CLIENT_LIST_CACHE = "clients-by-agent";
    private static final String KEY_PREFIX = "v2:";

    private final ClientRepository clientRepository;
    private final CacheManager cacheManager;

    @Cacheable(cacheNames = AGENT_CLIENT_LIST_CACHE, key = "T(com.scrooge.clientservice.service.ClientListCache).keyForAgent(#agentId)")
    public List<ClientEntity> getClientsByAgent(String agentId) {
        return clientRepository.findByAgentIdOrderByClientIdAsc(agentId).stream()
                .map(ClientListCache::copyOf)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    public void evictAgentList(String agentId) {
        Cache cache = resolveCache();
        if (cache == null || agentId == null || agentId.isBlank()) {
            return;
        }
        cache.evict(keyForAgent(agentId));
    }

    private Cache resolveCache() {
        return cacheManager.getCache(AGENT_CLIENT_LIST_CACHE);
    }

    public static String keyForAgent(String agentId) {
        return KEY_PREFIX + agentId;
    }

    private static ClientEntity copyOf(ClientEntity source) {
        ClientEntity copy = new ClientEntity();
        copy.setClientId(source.getClientId());
        copy.setAgentId(source.getAgentId());
        copy.setFirstName(source.getFirstName());
        copy.setLastName(source.getLastName());
        copy.setDateOfBirth(source.getDateOfBirth());
        copy.setGender(source.getGender());
        copy.setEmail(source.getEmail());
        copy.setPhone(source.getPhone());
        copy.setAddress(source.getAddress());
        copy.setCity(source.getCity());
        copy.setState(source.getState());
        copy.setCountry(source.getCountry());
        copy.setPostalCode(source.getPostalCode());
        copy.setVerificationStatus(source.getVerificationStatus());
        return copy;
    }
}
