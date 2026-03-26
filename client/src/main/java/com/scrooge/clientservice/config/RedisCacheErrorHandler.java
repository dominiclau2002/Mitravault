package com.scrooge.clientservice.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheErrorHandler;

/**
 * Cache error handler that degrades gracefully on Redis/cache failures.
 *
 * For get failures, Spring falls back to invoking the underlying method.
 * For put/evict/clear failures, the business operation continues while logging.
 */
@Slf4j
public class RedisCacheErrorHandler implements CacheErrorHandler {

    @Override
    public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
        log.warn("Cache GET failed; bypassing cache. cache={} key={} error={}",
                cacheName(cache), key, exception.getMessage());
    }

    @Override
    public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
        log.warn("Cache PUT failed; continuing without cache write. cache={} key={} error={}",
                cacheName(cache), key, exception.getMessage());
    }

    @Override
    public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
        log.warn("Cache EVICT failed; continuing. cache={} key={} error={}",
                cacheName(cache), key, exception.getMessage());
    }

    @Override
    public void handleCacheClearError(RuntimeException exception, Cache cache) {
        log.warn("Cache CLEAR failed; continuing. cache={} error={}",
                cacheName(cache), exception.getMessage());
    }

    private static String cacheName(Cache cache) {
        return cache == null ? "unknown" : cache.getName();
    }
}
