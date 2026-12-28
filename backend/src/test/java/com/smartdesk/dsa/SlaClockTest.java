package com.smartdesk.dsa;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class SlaClockTest {
    long now = 10_000_000L;

    @Test
    void scaleMakesMinutesPassFaster() {
        SlaClock c = new SlaClock(60, () -> now);
        Instant created = Instant.ofEpochMilli(now);
        now += 60_000;                                   // one real minute
        assertEquals(60.0, c.minutesSince(created), 0.001);
    }

    @Test
    void pauseFreezesAgeAndShiftKeepsItFrozenAfterResume() {
        SlaClock c = new SlaClock(1, () -> now);
        Instant created = Instant.ofEpochMilli(now);
        now += 5 * 60_000;
        c.pause();
        now += 10 * 60_000;                              // clock frozen for 10 minutes
        assertEquals(5.0, c.minutesSince(created), 0.001);
        long resumedAt = now;
        c.resume();
        Instant shifted = c.shiftAfterPause(created, resumedAt);
        assertEquals(5.0, c.minutesSince(shifted), 0.001);
    }

    @Test
    void rebaseKeepsElapsedMinutesWhenSpeedChanges() {
        SlaClock c = new SlaClock(1, () -> now);
        Instant created = Instant.ofEpochMilli(now);
        now += 30 * 60_000;
        double before = c.minutesSince(created);
        Instant rebased = c.rebase(created, 60);
        c.setScale(60);
        assertEquals(before, c.minutesSince(rebased), 0.01);
    }

    @Test
    void createdAtForElapsedGivesExactVirtualAge() {
        SlaClock c = new SlaClock(10, () -> now);
        assertEquals(45.0, c.minutesSince(c.createdAtForElapsed(45)), 0.01);
    }

    @Test
    void ageIsNeverNegative() {
        SlaClock c = new SlaClock(1, () -> now);
        assertEquals(0.0, c.minutesSince(Instant.ofEpochMilli(now + 100000)), 0.0);
    }
}
