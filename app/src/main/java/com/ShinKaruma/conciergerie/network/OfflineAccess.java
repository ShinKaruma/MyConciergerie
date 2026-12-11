package com.ShinKaruma.conciergerie.network;

import java.util.concurrent.TimeUnit;

final class OfflineAccess {
    static final long HOUR = TimeUnit.HOURS.toMillis(1);
    static final long LIMIT = 24 * HOUR;
    static final int FIRST_WARNING = 12;

    record Anchor(long wallTime, long elapsedTime, int bootCount) {}

    private OfflineAccess() {}

    static long age(Anchor anchor, long now, long elapsed, int bootCount) {
        if (anchor == null || anchor.wallTime() <= 0) return LIMIT;

        long wallAge = now - anchor.wallTime();
        if (anchor.bootCount() >= 0 && anchor.bootCount() == bootCount && elapsed >= anchor.elapsedTime()) {
            return Math.max(wallAge, elapsed - anchor.elapsedTime());
        }
        // After reboot there is no continuous monotonic clock. A rollback requires verification.
        return wallAge < 0 ? LIMIT : wallAge;
    }

    static int warningHour(long age, int lastWarningHour) {
        long hour = age / HOUR;
        return hour >= FIRST_WARNING && hour < 24 && hour > lastWarningHour ? (int) hour : 0;
    }

    static long nextCheckDelay(long age) {
        if (age >= LIMIT) return TimeUnit.MINUTES.toMillis(1);
        long boundary = age < FIRST_WARNING * HOUR ? FIRST_WARNING * HOUR : (age / HOUR + 1) * HOUR;
        return Math.min(boundary - age, TimeUnit.MINUTES.toMillis(1));
    }
}
