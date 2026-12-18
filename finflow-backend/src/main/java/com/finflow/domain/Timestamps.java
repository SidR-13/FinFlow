package com.finflow.domain;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * The one place that supplies the time stored on rows and returned in API responses.
 *
 * <p>The time is cut to whole microseconds, which is all PostgreSQL keeps (it rounds anything finer). Without that,
 * the response to the request that created a row (built from the object in memory) shows more digits than every
 * later response (built from the stored row), and a repeated request would not get the same bytes back.
 *
 * <p>The clock can be replaced so a test can use a time with a known fraction of a second.
 */
public final class Timestamps {

    private static volatile Clock clock = Clock.systemUTC();

    private Timestamps() {}

    public static Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    /** For tests only. Pass {@code null} to go back to the system clock. */
    public static void useClock(Clock replacement) {
        clock = replacement == null ? Clock.systemUTC() : replacement;
    }
}
