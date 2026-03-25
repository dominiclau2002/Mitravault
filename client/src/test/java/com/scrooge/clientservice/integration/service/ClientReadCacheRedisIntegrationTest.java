package com.scrooge.clientservice.integration.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.config.CacheConfig;
import com.scrooge.clientservice.config.CacheErrorHandlingConfig;
import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.repository.ClientRepository;
import com.scrooge.clientservice.service.ClientReadCache;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringJUnitConfig(classes = ClientReadCacheRedisIntegrationTest.TestConfig.class)
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = {
        "spring.cache.type=redis",
        "client-service.cache.client-ttl=300s"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClientReadCacheRedisIntegrationTest {

    @Container
    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @Autowired
    private ClientReadCache clientReadCache;

    @Autowired
    private ClientRepository clientRepository;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private RedisConnectionFactory redisConnectionFactory;

    @BeforeEach
    void clear() {
        var cache = cacheManager.getCache(ClientReadCache.OWNED_CLIENT_CACHE);
        if (cache != null) {
            cache.clear();
        }
        try (RedisConnection connection = redisConnectionFactory.getConnection()) {
            connection.serverCommands().flushAll();
        }
    }

    @Test
    void cacheRoundTripUsesRedisAndPreservesClientEntityType() {
        ClientEntity source = ownedClient(77L, "agent-77");
        when(clientRepository.findByClientIdAndAgentId(77L, "agent-77")).thenReturn(Optional.of(source));

        ClientEntity first = clientReadCache.getOwnedClient("agent-77", 77L);
        ClientEntity second = clientReadCache.getOwnedClient("agent-77", 77L);

        assertNotNull(first);
        assertNotNull(second);
        assertEquals(ClientEntity.class, second.getClass());
        assertEquals(77L, second.getClientId());
        assertEquals("agent-77", second.getAgentId());
        verify(clientRepository, times(1)).findByClientIdAndAgentId(77L, "agent-77");
    }

    @Test
    void corruptRedisEntryFallsBackToRepositoryViaCacheErrorHandler() {
        String redisKey = ClientReadCache.OWNED_CLIENT_CACHE + "::v2:agent-88:88";
        stringRedisTemplate.opsForValue().set(redisKey, "{\"broken\":\"payload\"}");

        ClientEntity source = ownedClient(88L, "agent-88");
        when(clientRepository.findByClientIdAndAgentId(88L, "agent-88")).thenReturn(Optional.of(source));

        ClientEntity resolved = clientReadCache.getOwnedClient("agent-88", 88L);

        assertNotNull(resolved);
        assertEquals(88L, resolved.getClientId());
        verify(clientRepository, times(1)).findByClientIdAndAgentId(88L, "agent-88");
    }

    @Test
    void evictRemovesCachedEntryAndForcesRepositoryReload() {
        ClientEntity firstSource = ownedClient(99L, "agent-99");
        firstSource.setFirstName("First");
        ClientEntity secondSource = ownedClient(99L, "agent-99");
        secondSource.setFirstName("Second");

        doReturn(Optional.of(firstSource))
                .doReturn(Optional.of(secondSource))
                .when(clientRepository).findByClientIdAndAgentId(99L, "agent-99");

        ClientEntity first = clientReadCache.getOwnedClient("agent-99", 99L);
        clientReadCache.evictOwnedClient("agent-99", 99L);
        ClientEntity second = clientReadCache.getOwnedClient("agent-99", 99L);

        assertEquals("First", first.getFirstName());
        assertEquals("Second", second.getFirstName());
        verify(clientRepository, times(2)).findByClientIdAndAgentId(99L, "agent-99");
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
    @Import({CacheConfig.class, CacheErrorHandlingConfig.class})
    static class TestConfig {
        @Bean(destroyMethod = "destroy")
        RedisConnectionFactory redisConnectionFactory() {
            if (!REDIS.isRunning()) {
                REDIS.start();
            }
            LettuceConnectionFactory factory =
                    new LettuceConnectionFactory(REDIS.getHost(), REDIS.getMappedPort(6379));
            factory.afterPropertiesSet();
            return factory;
        }

        @Bean
        StringRedisTemplate stringRedisTemplate(RedisConnectionFactory redisConnectionFactory) {
            return new StringRedisTemplate(redisConnectionFactory);
        }

        @Bean
        ClientRepository clientRepository() {
            return mock(ClientRepository.class);
        }

        @Bean
        ClientReadCache clientReadCache(ClientRepository clientRepository) {
            return new ClientReadCache(clientRepository);
        }
    }
}
