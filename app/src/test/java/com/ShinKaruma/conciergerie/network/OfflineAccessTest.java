package com.ShinKaruma.conciergerie.network;

import org.junit.Test;

import static com.ShinKaruma.conciergerie.network.OfflineAccess.*;
import static org.junit.Assert.*;

public class OfflineAccessTest {
    @Test
    public void warnsOncePerHourFromTwelveThroughTwentyThree() {
        assertEquals(0, warningHour(12 * HOUR - 1, 0));
        assertEquals(12, warningHour(12 * HOUR, 0));
        assertEquals(0, warningHour(13 * HOUR - 1, 12));
        assertEquals(13, warningHour(13 * HOUR, 12));
        assertEquals(23, warningHour(24 * HOUR - 1, 22));
        assertEquals(0, warningHour(LIMIT, 23));
    }

    @Test
    public void limitSurvivesProcessRestartAndWallClockRollbackDuringTheSameBoot() {
        Anchor verified = new Anchor(100 * HOUR, HOUR, 5);
        assertEquals(LIMIT - 1, age(verified, 100 * HOUR, 25 * HOUR - 1, 5));
        assertEquals(LIMIT, age(verified, 99 * HOUR, 25 * HOUR, 5));
    }

    @Test
    public void usesWallClockAcrossRebootsAndExpiresOnClockRollback() {
        Anchor verified = new Anchor(100 * HOUR, HOUR, 5);
        assertEquals(18 * HOUR, age(verified, 118 * HOUR, 15, 6));
        assertEquals(LIMIT, age(verified, 124 * HOUR, 15, 6));
        assertEquals(LIMIT, age(verified, 99 * HOUR, 15, 6));
        assertEquals(LIMIT, age(null, 124 * HOUR, 15, 6));
    }

    @Test
    public void schedulesChecksAtWarningAndExpiryBoundaries() {
        assertEquals(1, nextCheckDelay(12 * HOUR - 1));
        assertEquals(1, nextCheckDelay(LIMIT - 1));
    }
}
