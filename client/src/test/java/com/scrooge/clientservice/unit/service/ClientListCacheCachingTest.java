package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.repository.ClientRepository;
import com.scrooge.clientservice.service.ClientListCache;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig
@ContextConfiguration(classes = ClientListCacheCachingTest.TestConfig.class)
class ClientListCacheCachingTest {

    @Autowired
    private ClientListCache clientListCache;

    @Autowired
    private ClientRepository clientRepository;

    @Autowired
    private CacheManager cacheManager;

    @BeforeEach
    void clearCache() {
        cacheManager.getCache(ClientListCache.AGENT_CLIENT_LIST_CACHE).clear();
    }

    @Test
    void repeatedReadUsesCacheAndHitsRepositoryOnce() {
        when(clientRepository.findByAgentIdOrderByClientIdAsc("agent-1"))
                .thenReturn(List.of(client(1L, "agent-1"), client(2L, "agent-1")));

        List<ClientEntity> first = clientListCache.getClientsByAgent("agent-1");
        List<ClientEntity> second = clientListCache.getClientsByAgent("agent-1");

        assertEquals(2, first.size());
        assertEquals(2, second.size());
        verify(clientRepository, times(1)).findByAgentIdOrderByClientIdAsc("agent-1");
    }

    @Test
    void upsertUpdatesExistingCachedEntry() {
        clientListCache.getClientsByAgent("agent-2");
        ClientEntity updated = client(7L, "agent-2");
        updated.setFirstName("Updated");

        clientListCache.upsertClient("agent-2", updated);

        List<ClientEntity> current = clientListCache.getClientsByAgent("agent-2");
        assertEquals(1, current.size());
        assertEquals("Updated", current.get(0).getFirstName());
    }

    @Test
    void removeDeletesCachedEntryByClientId() {
        clientListCache.getClientsByAgent("agent-3");

        clientListCache.removeClient("agent-3", 11L);

        List<ClientEntity> current = clientListCache.getClientsByAgent("agent-3");
        assertEquals(1, current.size());
        assertEquals(12L, current.get(0).getClientId());
    }

    @Test
    void upsertAndRemoveNoopWhenAgentCacheNotLoaded() {
        clientListCache.upsertClient("agent-4", client(99L, "agent-4"));
        clientListCache.removeClient("agent-4", 99L);

        Cache cache = cacheManager.getCache(ClientListCache.AGENT_CLIENT_LIST_CACHE);
        Cache.ValueWrapper wrapper = cache.get(ClientListCache.keyForAgent("agent-4"));
        assertNull(wrapper);
    }

    private static ClientEntity client(Long clientId, String agentId) {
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
            ClientRepository repository = mock(ClientRepository.class);
            when(repository.findByAgentIdOrderByClientIdAsc("agent-2"))
                    .thenReturn(List.of(client(7L, "agent-2")));
            when(repository.findByAgentIdOrderByClientIdAsc("agent-3"))
                    .thenReturn(List.of(client(11L, "agent-3"), client(12L, "agent-3")));
            return repository;
        }

        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager(ClientListCache.AGENT_CLIENT_LIST_CACHE);
        }

        @Bean
        ClientListCache clientListCache(ClientRepository clientRepository, CacheManager cacheManager) {
            return new ClientListCache(clientRepository, cacheManager);
        }
    }
}
