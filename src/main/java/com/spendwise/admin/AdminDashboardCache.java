package com.spendwise.admin;

import java.time.Clock;
import java.time.Duration;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Short-lived in-memory cache for the platform-wide admin dashboard. The response is the same for every admin,
 * so a single slot is enough. Writes made through the admin API call {@link #invalidate()}; user-side writes
 * are not invalidated and show up after at most the TTL.
 */
@Component
public class AdminDashboardCache {
    private final Clock clock;
    private final Duration ttl;
    private Entry entry;

    @Autowired
    public AdminDashboardCache(@Value("${app.admin.dashboard-cache-ttl-seconds:60}") long ttlSeconds) {
        this(Clock.systemUTC(), Duration.ofSeconds(ttlSeconds));
    }

    AdminDashboardCache(Clock clock, Duration ttl) {
        this.clock = clock;
        this.ttl = ttl;
    }

    /** Returns the cached value while it is younger than the TTL, otherwise recomputes and stores it. */
    public synchronized <T> T get(Supplier<T> loader) {
        long now = clock.millis();
        if (entry != null && now < entry.expiresAtMillis()) {
            @SuppressWarnings("unchecked")
            T cached = (T) entry.value();
            return cached;
        }
        T value = loader.get();
        entry = new Entry(value, now + ttl.toMillis());
        return value;
    }

    public synchronized void invalidate() {
        entry = null;
    }

    private record Entry(Object value, long expiresAtMillis) {}
}
