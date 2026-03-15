package com.scrooge.clientservice.unit.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.scrooge.clientservice.security.JwksTtlCache;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class JwksTtlCacheTest {

    @Test
    void getWithLoaderUsesCachedValueWithinTtl() {
        AtomicLong ticker = new AtomicLong(0L);
        JwksTtlCache cache = new JwksTtlCache(Duration.ofSeconds(5), ticker::get);
        AtomicInteger loadCount = new AtomicInteger(0);

        String first = cache.get("jwks", () -> {
            loadCount.incrementAndGet();
            return "value-1";
        });
        ticker.addAndGet(Duration.ofSeconds(1).toNanos());
        String second = cache.get("jwks", () -> {
            loadCount.incrementAndGet();
            return "value-2";
        });

        assertEquals("value-1", first);
        assertEquals("value-1", second);
        assertEquals(1, loadCount.get());
    }

    @Test
    void getWithLoaderReloadsAfterTtlExpiry() {
        AtomicLong ticker = new AtomicLong(0L);
        JwksTtlCache cache = new JwksTtlCache(Duration.ofSeconds(2), ticker::get);
        AtomicInteger loadCount = new AtomicInteger(0);

        cache.get("jwks", () -> {
            loadCount.incrementAndGet();
            return "value-1";
        });
        ticker.addAndGet(Duration.ofSeconds(3).toNanos());
        String afterExpiry = cache.get("jwks", () -> {
            loadCount.incrementAndGet();
            return "value-2";
        });

        assertEquals("value-2", afterExpiry);
        assertEquals(2, loadCount.get());
    }

    @Test
    void zeroTtlBehavesAsNoCache() {
        AtomicLong ticker = new AtomicLong(0L);
        JwksTtlCache cache = new JwksTtlCache(Duration.ZERO, ticker::get);
        AtomicInteger loadCount = new AtomicInteger(0);

        String first = cache.get("jwks", () -> {
            loadCount.incrementAndGet();
            return "value-1";
        });
        String second = cache.get("jwks", () -> {
            loadCount.incrementAndGet();
            return "value-2";
        });

        assertEquals("value-1", first);
        assertEquals("value-2", second);
        assertEquals(2, loadCount.get());
        assertNull(cache.get("jwks"));
    }
}
