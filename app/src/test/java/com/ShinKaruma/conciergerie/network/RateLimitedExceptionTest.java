package com.ShinKaruma.conciergerie.network;

import org.junit.Test;
import java.time.Instant;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class RateLimitedExceptionTest {
    @Test
    public void acceptsSecondsAndHttpDates() {
        long now = Instant.parse("2026-12-10T11:00:00Z").toEpochMilli();
        assertEquals(now + 25_000, RateLimitedException.deadline("25", now, 4000));
        assertEquals(now + 30_000, RateLimitedException.deadline("Thu, 10 Dec 2026 11:00:30 GMT", now, 4000));
        assertEquals(now + 1000, RateLimitedException.deadline("0", now, 4000));
    }

    @Test
    public void invalidValuesUseBackoffAndJitter() {
        assertEquals(40_000, RateLimitedException.deadline("unknown", 30_000, 10_000));
        assertEquals(40_000, RateLimitedException.deadline("9999999999999999999999", 30_000, 10_000));
        assertEquals(40_000, RateLimitedException.deadline(null, 30_000, 10_000));
        long now = System.currentTimeMillis();
        long deadline = RateLimitedException.from(null, 3).retryAtMillis();
        assertTrue(deadline >= now + 4_000 && deadline <= System.currentTimeMillis() + 8_000);
    }
}
