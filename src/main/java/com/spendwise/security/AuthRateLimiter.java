package com.spendwise.security;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Fixed-window attempt counter keyed by an arbitrary string (client IP + endpoint). In-memory, per instance. */
public class AuthRateLimiter {
    public record Decision(boolean allowed, long retryAfterSeconds) {}

    private static final int SWEEP_EVERY_CALLS = 1000;

    private final int maxAttempts;
    private final long windowMillis;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final AtomicInteger calls = new AtomicInteger();

    public AuthRateLimiter(int maxAttempts, Duration window, Clock clock) {
        this.maxAttempts = maxAttempts;
        this.windowMillis = window.toMillis();
        this.clock = clock;
    }

    public Decision tryAcquire(String key) {
        long now = clock.millis();
        // Drop expired windows periodically so keys from one-off clients do not accumulate forever.
        if (calls.incrementAndGet() % SWEEP_EVERY_CALLS == 0) {
            windows.values().removeIf(window -> now - window.start >= windowMillis);
        }
        Decision[] decision = new Decision[1];
        windows.compute(key, (k, existing) -> {
            Window window = existing == null || now - existing.start >= windowMillis ? new Window(now) : existing;
            if (window.count < maxAttempts) {
                window.count++;
                decision[0] = new Decision(true, 0);
            } else {
                long remainingMillis = window.start + windowMillis - now;
                decision[0] = new Decision(false, Math.max(1, (remainingMillis + 999) / 1000));
            }
            return window;
        });
        return decision[0];
    }

    private static final class Window {
        final long start;
        int count;

        Window(long start) {
            this.start = start;
        }
    }
}
