package com.smartdesk.dsa;

import java.time.Instant;
import java.util.function.LongSupplier;

/**
 * The SLA clock. Real time can be sped up (scale) or frozen (pause) so an 8-hour shift can be shown in a minute.
 * All "how long has this ticket existed" questions go through here, so the SLA engine, the priority score and
 * the rules engine always agree on what "minutes" means.
 *
 * Pure Java, time source injected, so it can be unit tested without sleeping.
 */
public final class SlaClock {
    private final LongSupplier now;
    private volatile double scale;
    private volatile boolean paused;
    private volatile long pausedAtMs;

    public SlaClock(double scale, LongSupplier nowMs) {
        this.scale = Math.max(1, scale);
        this.now = nowMs;
    }

    public SlaClock(double scale) { this(scale, System::currentTimeMillis); }

    public double scale() { return scale; }
    public boolean paused() { return paused; }
    public long nowMs() { return now.getAsLong(); }

    /** The instant the clock currently "shows": frozen at the pause moment while paused. */
    public long referenceMs() { return paused ? pausedAtMs : now.getAsLong(); }

    /** Virtual minutes between two instants; {@code end == null} means "up to the clock's current reference". */
    public double elapsedMin(Instant from, Instant end) {
        long to = end != null ? end.toEpochMilli() : referenceMs();
        return Math.max(0, (to - from.toEpochMilli()) / 60000.0 * scale);
    }

    /** Virtual minutes since {@code t}, using the clock reference as "now". */
    public double minutesSince(Instant t) { return elapsedMin(t, null); }

    // ---- state changes (the caller re-bases stored timestamps with the helpers below) ----------------------

    /** New createdAt that keeps the ticket's elapsed virtual minutes unchanged after a speed change. */
    public Instant rebase(Instant createdAt, double newScale) {
        double el = elapsedMin(createdAt, null);
        return Instant.ofEpochMilli(referenceMs() - (long) (el / Math.max(1, newScale) * 60000));
    }

    public void setScale(double s) { this.scale = Math.max(1, s); }

    public void pause() {
        if (paused) return;
        pausedAtMs = now.getAsLong();
        paused = true;
    }

    /** New createdAt after resume: shifted forward by the time the clock was frozen (the ticket did not age). */
    public Instant shiftAfterPause(Instant createdAt, long resumedAtMs) {
        long shift = resumedAtMs - Math.max(pausedAtMs, createdAt.toEpochMilli());
        return shift > 0 ? createdAt.plusMillis(shift) : createdAt;
    }

    public void resume() { paused = false; }

    /** createdAt that makes a ticket's elapsed time exactly {@code minutes} virtual minutes - used by the demo "force breach". */
    public Instant createdAtForElapsed(double minutes) {
        return Instant.ofEpochMilli(referenceMs() - (long) (minutes / scale * 60000));
    }
}
