package com.spendwise.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class AdminDashboardCacheTest {

    @Test
    void returnsSameObjectWithinTtlAndRecomputesAfterTtl() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-01T00:00:00Z"));
        AdminDashboardCache cache = new AdminDashboardCache(clock, Duration.ofSeconds(60));
        AtomicInteger loads = new AtomicInteger();

        Object first = cache.get(() -> new Object() { final int n = loads.incrementAndGet(); });
        clock.advance(Duration.ofSeconds(59));
        Object second = cache.get(() -> new Object() { final int n = loads.incrementAndGet(); });
        assertSame(first, second);
        assertEquals(1, loads.get());

        clock.advance(Duration.ofSeconds(2));
        Object third = cache.get(() -> new Object() { final int n = loads.incrementAndGet(); });
        assertNotSame(first, third);
        assertEquals(2, loads.get());
    }

    @Test
    void invalidateForcesRecompute() {
        AdminDashboardCache cache = new AdminDashboardCache(new MutableClock(Instant.EPOCH), Duration.ofSeconds(60));
        Object first = cache.get(Object::new);
        cache.invalidate();
        assertNotSame(first, cache.get(Object::new));
    }

    @Test
    void usersPageSizeIsClampedToTwoHundredAndDefaultsToFifty() {
        assertEquals(200, AdminController.usersPageRequest(0, 500).getPageSize());
        assertEquals(200, AdminController.usersPageRequest(0, 200).getPageSize());
        assertEquals(1, AdminController.usersPageRequest(0, 0).getPageSize());
        assertEquals(50, AdminController.usersPageRequest(null, null).getPageSize());
        assertEquals(0, AdminController.usersPageRequest(-3, null).getPageNumber());
    }

    /** Clock whose time the test moves by hand. */
    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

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
