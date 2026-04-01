package com.scrooge.clientservice.config;

import java.util.concurrent.Callable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.lang.Nullable;

/**
 * Cache decorator that logs operation-level visibility for Redis cache usage.
 */
@Slf4j
@RequiredArgsConstructor
public class LoggingCache implements Cache {

    private final Cache delegate;

    @Override
    public String getName() {
        return delegate.getName();
    }

    @Override
    public Object getNativeCache() {
        return delegate.getNativeCache();
    }

    @Override
    @Nullable
    public ValueWrapper get(Object key) {
        ValueWrapper wrapper = delegate.get(key);
        log.info("Cache GET cache={} key={} outcome={}", getName(), key, wrapper == null ? "MISS" : "HIT");
        return wrapper;
    }

    @Override
    @Nullable
    public <T> T get(Object key, @Nullable Class<T> type) {
        T value = delegate.get(key, type);
        log.info("Cache GET_TYPED cache={} key={} outcome={}", getName(), key, value == null ? "MISS" : "HIT");
        return value;
    }

    @Override
    @Nullable
    public <T> T get(Object key, Callable<T> valueLoader) {
        T value = delegate.get(key, valueLoader);
        log.info("Cache GET_LOADER cache={} key={} outcome={}", getName(), key, value == null ? "MISS" : "HIT");
        return value;
    }

    @Override
    public void put(Object key, @Nullable Object value) {
        delegate.put(key, value);
        log.info("Cache PUT cache={} key={}", getName(), key);
    }

    @Override
    @Nullable
    public ValueWrapper putIfAbsent(Object key, @Nullable Object value) {
        ValueWrapper existing = delegate.putIfAbsent(key, value);
        log.info("Cache PUT_IF_ABSENT cache={} key={} outcome={}", getName(), key, existing == null ? "CREATED" : "EXISTS");
        return existing;
    }

    @Override
    public void evict(Object key) {
        delegate.evict(key);
        log.info("Cache EVICT cache={} key={}", getName(), key);
    }

    @Override
    public boolean evictIfPresent(Object key) {
        boolean evicted = delegate.evictIfPresent(key);
        log.info("Cache EVICT_IF_PRESENT cache={} key={} evicted={}", getName(), key, evicted);
        return evicted;
    }

    @Override
    public void clear() {
        delegate.clear();
        log.info("Cache CLEAR cache={}", getName());
    }

    @Override
    public boolean invalidate() {
        boolean invalidated = delegate.invalidate();
        log.info("Cache INVALIDATE cache={} invalidated={}", getName(), invalidated);
        return invalidated;
    }
}
