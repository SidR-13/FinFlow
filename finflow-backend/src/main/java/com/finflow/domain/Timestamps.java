package com.finflow.domain;

import java.time.Clock;
import java.time.Instant;

/**
 * The one place that supplies the time stored on rows and returned in API responses.
 *
 * <p>The clock can be replaced so a test can use a time with a known fraction of a second.
 */
public final class Timestamps {

    private static volatile Clock clock = Clock.systemUTC();

    private Timestamps() {}

    public static Instant now() {
        return clock.instant();
    }

    /** For tests only. Pass {@code null} to go back to the system clock. */
    public static void useClock(Clock replacement) {
        clock = replacement == null ? Clock.systemUTC() : replacement;
    }
}
