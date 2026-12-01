package com.spendwise.common;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * The single zone for user-facing "today", "current month" and month buckets.
 * Instants stay in UTC storage; only calendar decisions use this zone.
 */
public final class AppZone {
    public static final ZoneId APP_ZONE = ZoneId.of("Asia/Kolkata");

    private AppZone() {
    }

    public static LocalDate today() {
        return LocalDate.now(APP_ZONE);
    }

    /** First day of the current month in the app zone. */
    public static LocalDate currentMonth() {
        return today().withDayOfMonth(1);
    }

    /** First day of the month that contains the instant, as seen in the app zone. */
    public static LocalDate monthOf(Instant instant) {
        return instant.atZone(APP_ZONE).toLocalDate().withDayOfMonth(1);
    }

    /** Instant of local midnight on the first day of the month containing {@code month}. */
    public static Instant startOfMonth(LocalDate month) {
        return month.withDayOfMonth(1).atStartOfDay(APP_ZONE).toInstant();
    }

    /** Instant of local midnight on the first day of the month after the one containing {@code month}. */
    public static Instant startOfNextMonth(LocalDate month) {
        return month.withDayOfMonth(1).plusMonths(1).atStartOfDay(APP_ZONE).toInstant();
    }
}
