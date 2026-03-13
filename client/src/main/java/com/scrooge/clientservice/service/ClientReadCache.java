package com.scrooge.clientservice.service;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.fault.NotFoundException;
import com.scrooge.clientservice.repository.ClientRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-through cache for ownership-scoped client lookups.
 * Cache key includes both agent id and client id to enforce ownership boundaries.
 */
@Component
@RequiredArgsConstructor
public class ClientReadCache {
    public static final String OWNED_CLIENT_CACHE = "owned-client-by-agent";

    private final ClientRepository clientRepository;

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = OWNED_CLIENT_CACHE, key = "#agentId + ':' + #clientId")
    public ClientEntity getOwnedClient(String agentId, Long clientId) {
        return clientRepository.findByClientIdAndAgentId(clientId, agentId)
                .map(ClientReadCache::copyOf)
                .orElseThrow(() -> new NotFoundException("Client not found"));
    }

    @CacheEvict(cacheNames = OWNED_CLIENT_CACHE, key = "#agentId + ':' + #clientId")
    public void evictOwnedClient(String agentId, Long clientId) {
        // Annotation-driven eviction.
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
