package com.scrooge.clientservice.security;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import org.springframework.cache.Cache;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;

/**
 * TTL cache for Nimbus JWKS retrieval.
 * NimbusJwtDecoder uses Cache#get(key, valueLoader) to fetch JWKS;
 * this implementation stores loaded values for the configured TTL.
 */
public class JwksTtlCache implements Cache {
    private static final String CACHE_NAME = "jwk-ttl-cache";

    private final Map<Object, Entry> store = new ConcurrentHashMap<>();
    private final long ttlNanos;
    private final LongSupplier nanoTime;

    public JwksTtlCache(Duration ttl) {
        this(ttl, System::nanoTime);
    }

    public JwksTtlCache(Duration ttl, LongSupplier nanoTime) {
        if (ttl == null) {
            throw new IllegalArgumentException("JWKS cache TTL must not be null");
        }
        if (ttl.isNegative()) {
            throw new IllegalArgumentException("JWKS cache TTL must not be negative");
        }
        this.ttlNanos = ttl.toNanos();
        this.nanoTime = nanoTime;
    }

    @Override
    @NonNull
    public String getName() {
        return CACHE_NAME;
    }

    @Override
    @NonNull
    public Object getNativeCache() {
        return store;
    }

    @Override
    @Nullable
    public ValueWrapper get(@NonNull Object key) {
        Object value = getValueIfPresent(key);
        return value == null ? null : () -> value;
    }

    @Override
    @Nullable
    public <T> T get(@NonNull Object key, @Nullable Class<T> type) {
        Object value = getValueIfPresent(key);
        if (value == null) {
            return null;
        }
        if (type == null || type.isInstance(value)) {
            return type == null ? (T) value : type.cast(value);
        }
        return null;
    }

    @Override
    public <T> T get(@NonNull Object key, @NonNull Callable<T> valueLoader) {
        T cached = get(key, (Class<T>) null);
        if (cached != null) {
            return cached;
        }
        try {
            T loaded = valueLoader.call();
            if (loaded != null) {
                put(key, loaded);
            }
            return loaded;
        } catch (Exception e) {
            throw new ValueRetrievalException(key, valueLoader, e);
        }
    }

    @Override
    public void put(@NonNull Object key, @Nullable Object value) {
        if (ttlNanos <= 0L || value == null) {
            store.remove(key);
            return;
        }
        long expiresAt = nanoTime.getAsLong() + ttlNanos;
        store.put(key, new Entry(value, expiresAt));
    }

    @Override
    public void evict(@NonNull Object key) {
        store.remove(key);
    }

    @Override
    public void clear() {
        store.clear();
    }

    private Object getValueIfPresent(Object key) {
        Entry entry = store.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.expiresAtNanos <= nanoTime.getAsLong()) {
            store.remove(key, entry);
            return null;
        }
        return entry.value;
    }

    private record Entry(Object value, long expiresAtNanos) {
    }
}
