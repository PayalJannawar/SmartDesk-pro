package com.smartdesk.dsa;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Greedy engineer selection.  For the ticket on top of the global heap we score every engineer
 * and pick the locally best one (no back-tracking).
 *
 *   skill match      40  (team in engineer's skills)
 *   workload         25 * (1 - load/capacity)
 *   queue capacity   15 * freeSlots/capacity
 *   availability     10  (hard constraint - unavailable engineers are not eligible)
 *   experience       10 * min(years,10)/10     (x2 for Sev-1/Sev-2)
 *   senior bonus     30  only for escalated tickets
 *
 * Hard constraints: available == true and load < capacity.
 *
 * Senior capacity is protected for escalations:
 *   - an ESCALATED ticket may only go to a senior engineer. If no senior can take it right now the
 *     result is "nobody eligible" and the ticket keeps waiting at the top of the global heap.
 *   - a NORMAL Sev-3 / Sev-4 ticket does not go to a senior while a junior with the skill is free, and a
 *     senior never fills the last {@link #reserve(int)} slots of the queue with normal tickets.
 *   - Sev-1 / Sev-2 tickets may use any engineer (critical work should reach experienced people).
 */
public final class GreedyAssigner {
    private GreedyAssigner() {}

    public record EngineerView(long id, String name, Set<String> skills, int experienceYears,
                               int capacity, int load, boolean available, boolean senior) {}

    public record Candidate(long id, String name, boolean eligible, String reason,
                            double skill, double workload, double capacity, double availability,
                            double experience, double seniorBonus, double total) {}

    public record Decision(Candidate chosen, List<Candidate> table) {}

    public static Decision choose(String team, int severity, int escalationLevel, List<EngineerView> engineers) {
        return choose(team, severity, escalationLevel, engineers, true);
    }

    /** protectSeniors=false switches off the "keep seniors free for escalations" rules (used to measure what that policy costs). */
    public static Decision choose(String team, int severity, int escalationLevel, List<EngineerView> engineers, boolean protectSeniors) {
        List<Candidate> table = new ArrayList<>();
        boolean escalated = escalationLevel > 0;
        boolean lowSeverity = severity >= 3;
        // a junior engineer who has the skill and can still take a ticket
        boolean skilledJuniorFree = engineers.stream().anyMatch(x -> !x.senior() && x.available()
                && x.load() < x.capacity() && x.skills().contains(team));
        for (EngineerView e : engineers) {
            String reason = null;
            if (!e.available()) reason = "unavailable";
            else if (e.load() >= e.capacity()) reason = "queue full";
            else if (escalated && !e.senior()) reason = "escalation needs senior";
            else if (protectSeniors && !escalated && e.senior() && lowSeverity) {
                if (skilledJuniorFree) reason = "senior kept free for escalations";
                else if (e.load() >= e.capacity() - reserve(e.capacity())) reason = "slots reserved for escalations";
            }
            boolean eligible = reason == null;

            double skill = e.skills().contains(team) ? 40 : 0;
            double workload = e.capacity() == 0 ? 0 : 25.0 * (1.0 - (double) e.load() / e.capacity());
            double cap = e.capacity() == 0 ? 0 : 15.0 * Math.max(0, e.capacity() - e.load()) / e.capacity();
            double avail = e.available() ? 10 : 0;
            double expW = severity <= 2 ? 20 : 10;
            double exp = expW * Math.min(e.experienceYears(), 10) / 10.0;
            double senior = (escalationLevel > 0 && e.senior()) ? 30 : 0;
            double total = round(skill + workload + cap + avail + exp + senior);
            table.add(new Candidate(e.id(), e.name(), eligible, reason,
                    skill, round(workload), round(cap), avail, round(exp), senior, total));
        }
        table.sort(Comparator.comparing(Candidate::eligible).reversed()
                .thenComparing(Comparator.comparingDouble(Candidate::total).reversed())
                .thenComparingLong(Candidate::id));
        Candidate best = (!table.isEmpty() && table.get(0).eligible()) ? table.get(0) : null;
        return new Decision(best, table);
    }

    /** Queue slots a senior keeps free for escalated tickets. */
    public static int reserve(int capacity) { return capacity >= 5 ? 2 : 1; }

    private static double round(double v) { return Math.round(v * 100.0) / 100.0; }
}
