package com.spendwise.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class AppZoneTest {
    @Test
    void instantAfterIstMidnightBelongsToNextMonth() {
        // 2026-11-30T19:00Z is 2026-12-01 00:30 in Asia/Kolkata.
        Instant instant = Instant.parse("2026-11-30T19:00:00Z");

        assertEquals(LocalDate.of(2026, 12, 1), AppZone.monthOf(instant));
    }

    @Test
    void monthStartIsIstMidnightExpressedAsUtc() {
        assertEquals(Instant.parse("2026-11-30T18:30:00Z"), AppZone.startOfMonth(LocalDate.of(2026, 12, 15)));
        assertEquals(Instant.parse("2026-12-31T18:30:00Z"), AppZone.startOfNextMonth(LocalDate.of(2026, 12, 15)));
    }
}
