package com.scrooge.clientservice.service;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.repository.ClientRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;

/**
 * Cache for agent-scoped client lists used by GET /api/v1/clients.
 * Maintained on write paths to keep list reads hot between screen transitions.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClientListCache {
    public static final String AGENT_CLIENT_LIST_CACHE = "clients-by-agent";
    private static final String KEY_PREFIX = "v2:";
    private static final Comparator<ClientEntity> BY_CLIENT_ID =
            Comparator.comparing(ClientEntity::getClientId, Comparator.nullsLast(Long::compareTo));

    private final ClientRepository clientRepository;
    private final CacheManager cacheManager;

    @Cacheable(cacheNames = AGENT_CLIENT_LIST_CACHE, key = "T(com.scrooge.clientservice.service.ClientListCache).keyForAgent(#agentId)")
    public List<ClientEntity> getClientsByAgent(String agentId) {
        return clientRepository.findByAgentIdOrderByClientIdAsc(agentId).stream()
                .map(ClientListCache::copyOf)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    public void upsertClient(String agentId, ClientEntity client) {
        Cache cache = resolveCache();
        if (cache == null || client == null) {
            return;
        }
        String key = keyForAgent(agentId);
        List<ClientEntity> cached = readCachedList(cache, key);
        if (cached == null) {
            return;
        }
        List<ClientEntity> updated = new ArrayList<>(cached);
        boolean replaced = false;
        for (int i = 0; i < updated.size(); i++) {
            if (equalsClientId(updated.get(i), client.getClientId())) {
                updated.set(i, copyOf(client));
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            updated.add(copyOf(client));
        }
        updated.sort(BY_CLIENT_ID);
        cache.put(key, updated);
    }

    public void removeClient(String agentId, Long clientId) {
        Cache cache = resolveCache();
        if (cache == null || clientId == null) {
            return;
        }
        String key = keyForAgent(agentId);
        List<ClientEntity> cached = readCachedList(cache, key);
        if (cached == null) {
            return;
        }
        List<ClientEntity> updated = cached.stream()
                .filter(client -> !equalsClientId(client, clientId))
                .map(ClientListCache::copyOf)
                .collect(Collectors.toCollection(ArrayList::new));
        cache.put(key, updated);
    }

    private Cache resolveCache() {
        return cacheManager.getCache(AGENT_CLIENT_LIST_CACHE);
    }

    public static String keyForAgent(String agentId) {
        return KEY_PREFIX + agentId;
    }

    private static boolean equalsClientId(ClientEntity client, Long clientId) {
        return client != null && clientId != null && clientId.equals(client.getClientId());
    }

    private static List<ClientEntity> readCachedList(Cache cache, String key) {
        Cache.ValueWrapper wrapper = cache.get(key);
        if (wrapper == null) {
            return null;
        }
        Object value = wrapper.get();
        if (!(value instanceof List<?> raw)) {
            cache.evict(key);
            return null;
        }
        List<ClientEntity> result = new ArrayList<>(raw.size());
        for (Object item : raw) {
            if (!(item instanceof ClientEntity entity)) {
                log.warn("Invalid clients-by-agent cache payload; evicting key={}", key);
                cache.evict(key);
                return null;
            }
            result.add(copyOf(entity));
        }
        return result;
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
