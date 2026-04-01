package com.scrooge.clientservice.config;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.lang.Nullable;

/**
 * CacheManager decorator that wraps caches with operation logging.
 */
@RequiredArgsConstructor
public class LoggingCacheManager implements CacheManager {

    private final CacheManager delegate;
    private final Map<String, Cache> wrappedCaches = new ConcurrentHashMap<>();

    @Override
    @Nullable
    public Cache getCache(String name) {
        Cache cache = delegate.getCache(name);
        if (cache == null) {
            return null;
        }
        return wrappedCaches.computeIfAbsent(name, ignored -> new LoggingCache(cache));
    }

    @Override
    public Collection<String> getCacheNames() {
        return delegate.getCacheNames();
    }
}
