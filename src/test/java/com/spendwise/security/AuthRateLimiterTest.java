package com.spendwise.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class AuthRateLimiterTest {
    @Test
    void allowsAttemptsUpToTheLimit() {
        AuthRateLimiter limiter = new AuthRateLimiter(3, Duration.ofMinutes(1), new TestClock());

        for (int i = 0; i < 3; i++) {
            assertTrue(limiter.tryAcquire("ip-a").allowed());
        }
    }

    @Test
    void blocksAttemptsOverTheLimitWithRetryAfter() {
        AuthRateLimiter limiter = new AuthRateLimiter(3, Duration.ofMinutes(1), new TestClock());
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire("ip-a");
        }

        AuthRateLimiter.Decision blocked = limiter.tryAcquire("ip-a");

        assertFalse(blocked.allowed());
        assertEquals(60, blocked.retryAfterSeconds());
    }

    @Test
    void keysAreCountedIndependently() {
        AuthRateLimiter limiter = new AuthRateLimiter(1, Duration.ofMinutes(1), new TestClock());
        limiter.tryAcquire("ip-a");

        assertFalse(limiter.tryAcquire("ip-a").allowed());
        assertTrue(limiter.tryAcquire("ip-b").allowed());
    }

    @Test
    void windowResetsOnceItHasElapsed() {
        TestClock clock = new TestClock();
        AuthRateLimiter limiter = new AuthRateLimiter(1, Duration.ofMinutes(1), clock);
        limiter.tryAcquire("ip-a");
        assertFalse(limiter.tryAcquire("ip-a").allowed());

        clock.advance(Duration.ofSeconds(59));
        AuthRateLimiter.Decision stillBlocked = limiter.tryAcquire("ip-a");
        assertFalse(stillBlocked.allowed());
        assertEquals(1, stillBlocked.retryAfterSeconds());

        clock.advance(Duration.ofSeconds(1));
        assertTrue(limiter.tryAcquire("ip-a").allowed());
    }

    /** Clock whose time only moves when a test advances it. */
    private static final class TestClock extends Clock {
        private Instant now = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
