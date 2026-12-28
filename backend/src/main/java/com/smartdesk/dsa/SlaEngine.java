package com.smartdesk.dsa;

/** SLA rules:  Sev-1 30 min, Sev-2 60 min, Sev-3 240 min, Sev-4 480 min.   Remaining = Target - Elapsed. */
public final class SlaEngine {
    private SlaEngine() {}

    public enum State { OK, WARNING, BREACHED }

    public static int targetMinutes(int severity) {
        return switch (severity) {
            case 1 -> 30;
            case 2 -> 60;
            case 3 -> 240;
            default -> 480;
        };
    }

    public static double remaining(int targetMin, double elapsedMin) {
        return targetMin - elapsedMin;
    }

    /** remaining <= 0 -> BREACHED (escalate).  Last 25 % of the budget -> WARNING. */
    public static State state(int targetMin, double elapsedMin) {
        double rem = remaining(targetMin, elapsedMin);
        if (rem <= 0) return State.BREACHED;
        if (rem <= 0.25 * targetMin) return State.WARNING;
        return State.OK;
    }
}
