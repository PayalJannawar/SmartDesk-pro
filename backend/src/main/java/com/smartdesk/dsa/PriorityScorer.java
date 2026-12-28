package com.smartdesk.dsa;

/**
 * Priority score used as the heap key.  Priority belongs to the incident-management system
 * (NOT the customer): it is derived from severity, how much of the SLA budget is burnt,
 * the blast radius found by graph traversal and the escalation level.
 *
 *   score = severityBase + 400*min(elapsed/target,1) + 100*min(max(elapsed/target-1,0),2)
 *           + 25*impactedServices + 250*escalationLevel
 *
 * Because the SLA term grows with time an old Sev-3 eventually overtakes a fresh Sev-2
 * (starvation prevention) - that is why the queues must be reordered continuously.
 */
public final class PriorityScorer {
    private PriorityScorer() {}

    public static double severityBase(int severity) {
        return switch (severity) {
            case 1 -> 1000;
            case 2 -> 600;
            case 3 -> 300;
            default -> 100;
        };
    }

    public static double score(int severity, int slaTargetMin, double elapsedMin, int impactCount, int escalationLevel) {
        double frac = slaTargetMin <= 0 ? 1 : Math.max(0, elapsedMin / slaTargetMin);
        double urgency = 400 * Math.min(frac, 1.0) + 100 * Math.min(Math.max(frac - 1, 0), 2);
        return severityBase(severity) + urgency + 25.0 * impactCount + 250.0 * escalationLevel;
    }
}
