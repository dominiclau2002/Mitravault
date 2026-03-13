package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.repository.ClientRepository;
import com.scrooge.clientservice.service.ClientReadCache;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig
@ContextConfiguration(classes = ClientReadCacheCachingTest.TestConfig.class)
class ClientReadCacheCachingTest {

    @Autowired
    private ClientReadCache clientReadCache;

    @Autowired
    private ClientRepository clientRepository;

    @Autowired
    private CacheManager cacheManager;

    @BeforeEach
    void clearCache() {
        cacheManager.getCache(ClientReadCache.OWNED_CLIENT_CACHE).clear();
    }

    @Test
    void repeatedReadUsesCacheAndHitsRepositoryOnce() {
        ClientEntity source = ownedClient(7L, "agent-1");
        when(clientRepository.findByClientIdAndAgentId(7L, "agent-1")).thenReturn(Optional.of(source));

        ClientEntity first = clientReadCache.getOwnedClient("agent-1", 7L);
        ClientEntity second = clientReadCache.getOwnedClient("agent-1", 7L);

        assertEquals(7L, first.getClientId());
        assertEquals(7L, second.getClientId());
        assertNotSame(source, first);
        verify(clientRepository, times(1)).findByClientIdAndAgentId(7L, "agent-1");
    }

    @Test
    void evictForcesReloadFromRepository() {
        ClientEntity source = ownedClient(8L, "agent-2");
        when(clientRepository.findByClientIdAndAgentId(8L, "agent-2")).thenReturn(Optional.of(source));

        clientReadCache.getOwnedClient("agent-2", 8L);
        clientReadCache.evictOwnedClient("agent-2", 8L);
        clientReadCache.getOwnedClient("agent-2", 8L);

        verify(clientRepository, times(2)).findByClientIdAndAgentId(8L, "agent-2");
    }

    @Test
    void ownerIsPartOfCacheKey() {
        ClientEntity source = ownedClient(9L, "agent-3");
        when(clientRepository.findByClientIdAndAgentId(9L, "agent-3")).thenReturn(Optional.of(source));
        when(clientRepository.findByClientIdAndAgentId(9L, "agent-4")).thenReturn(Optional.empty());

        clientReadCache.getOwnedClient("agent-3", 9L);
        try {
            clientReadCache.getOwnedClient("agent-4", 9L);
        } catch (RuntimeException ignored) {
            // expected: missing ownership should not hit owner cache entry
        }

        verify(clientRepository, times(1)).findByClientIdAndAgentId(9L, "agent-3");
        verify(clientRepository, times(1)).findByClientIdAndAgentId(9L, "agent-4");
    }

    private static ClientEntity ownedClient(Long clientId, String agentId) {
        ClientEntity entity = new ClientEntity();
        entity.setClientId(clientId);
        entity.setAgentId(agentId);
        entity.setFirstName("Jane");
        entity.setLastName("Doe");
        return entity;
    }

    @Configuration
    @EnableCaching
    static class TestConfig {
        @Bean
        ClientRepository clientRepository() {
            return mock(ClientRepository.class);
        }

        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager(ClientReadCache.OWNED_CLIENT_CACHE);
        }

        @Bean
        ClientReadCache clientReadCache(ClientRepository clientRepository) {
            return new ClientReadCache(clientRepository);
        }
    }
}
