package com.ShinKaruma.conciergerie.network;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

public final class RateLimitedException extends IOException {
    private final long retryAtMillis;

    private RateLimitedException(long retryAtMillis) {
        super("API rate limit reached");
        this.retryAtMillis = retryAtMillis;
    }

    public long retryAtMillis() {
        return retryAtMillis;
    }

    public static RateLimitedException until(long deadline) {
        return new RateLimitedException(deadline);
    }

    public static RateLimitedException from(String header, int attempts) {
        long now = System.currentTimeMillis();
        long maximum = Math.min(300_000L, 2_000L << Math.min(8, Math.max(0, attempts - 1)));
        long jitter = ThreadLocalRandom.current().nextLong(maximum / 2, maximum + 1);
        return until(deadline(header, now, jitter));
    }

    static long deadline(String header, long now, long fallback) {
        if (header != null) {
            String value = header.trim();
            try {
                if (value.matches("[0-9]+")) {
                    long seconds = Long.parseLong(value);
                    return Math.addExact(now, Math.max(1000L, Math.multiplyExact(seconds, 1000L)));
                }
                long date = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
                        .toInstant().toEpochMilli();
                if (date > now) return date;
            } catch (RuntimeException ignored) {
                // Invalid or out-of-range values fall back to bounded jitter.
            }
        }
        return now + fallback;
    }
}
