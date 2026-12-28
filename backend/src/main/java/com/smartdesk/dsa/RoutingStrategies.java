package com.smartdesk.dsa;

import com.smartdesk.dsa.GreedyAssigner.Candidate;
import com.smartdesk.dsa.GreedyAssigner.Decision;
import com.smartdesk.dsa.GreedyAssigner.EngineerView;
import java.util.*;

/**
 * Pluggable "who gets this ticket?" strategies (strategy pattern). The heap still decides WHICH ticket goes next;
 * a strategy only decides WHO receives it.
 *
 *  - ROUND_ROBIN       : rotate through eligible agents (Zendesk lists round robin as an assignment option).
 *  - SPARE_CAPACITY    : eligible agent with the most free capacity, ties -> waited longest (Zendesk omnichannel default).
 *  - SMART             : this project's greedy scorer (skill + workload + capacity + availability + experience).
 *
 * Eligibility for the two baselines mirrors Zendesk's description: agent is available, has spare capacity and the
 * ticket's skill. If NOBODY eligible has the skill the skill requirement is dropped ("skills fallback", which models the
 * skills timeout). An escalated ticket goes to a senior agent only, for every strategy, so the comparison is fair.
 */
public final class RoutingStrategies {
    private RoutingStrategies() {}

    public interface Strategy {
        String id();
        String label();
        String description();
        Decision choose(String team, int severity, int escalationLevel, List<EngineerView> engineers);
        /** Called once an assignment is really made (what-if calls to choose() must not change state). */
        default void onAssigned(long engineerId) {}
    }

    public static Strategy byId(String id) {
        return switch (id == null ? "" : id.toUpperCase()) {
            case "ROUND_ROBIN" -> new RoundRobin();
            case "SPARE_CAPACITY" -> new SpareCapacity();
            default -> new Smart();
        };
    }

    // ----- shared hard constraints -------------------------------------------------------------------
    static String hardReason(EngineerView e, int escalation) {
        if (!e.available()) return "unavailable";
        if (e.load() >= e.capacity()) return "queue full";
        if (escalation > 0 && !e.senior()) return "escalation needs senior";
        return null;
    }

    private static Candidate cand(EngineerView e, String reason, double total) {
        return new Candidate(e.id(), e.name(), reason == null, reason, 0, 0, 0, 0, 0, 0, Math.round(total * 100.0) / 100.0);
    }

    /** reasons[i] null = eligible; applies the skills requirement with fallback. Returns the reason list aligned with engineers. */
    static List<String> eligibility(String team, int escalation, List<EngineerView> engs) {
        List<String> reasons = new ArrayList<>();
        boolean anySkilled = false;
        for (EngineerView e : engs) if (hardReason(e, escalation) == null && e.skills().contains(team)) anySkilled = true;
        for (EngineerView e : engs) {
            String r = hardReason(e, escalation);
            if (r == null && anySkilled && !e.skills().contains(team)) r = "missing skill " + team;
            reasons.add(r);
        }
        return reasons;
    }

    // ----- ROUND ROBIN ----------------------------------------------------------------------------------
    public static final class RoundRobin implements Strategy {
        private long lastId = -1;
        public String id() { return "ROUND_ROBIN"; }
        public String label() { return "Round robin"; }
        public String description() { return "Take turns among eligible agents. Fair and simple, but ignores urgency, experience and how loaded each agent is."; }

        public Decision choose(String team, int severity, int escalation, List<EngineerView> engs) {
            List<String> reasons = eligibility(team, escalation, engs);
            int n = engs.size(), start = 0;
            for (int i = 0; i < n; i++) if (engs.get(i).id() == lastId) start = (i + 1) % n;
            int pick = -1;
            for (int k = 0; k < n && pick < 0; k++) {
                int i = (start + k) % n;
                if (reasons.get(i) == null) pick = i;
            }
            List<Candidate> table = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int dist = ((i - start) % n + n) % n;               // 0 = next in rotation
                table.add(cand(engs.get(i), reasons.get(i), reasons.get(i) == null ? n - dist : 0));
            }
            table.sort(Comparator.comparing(Candidate::eligible).reversed().thenComparing(Comparator.comparingDouble(Candidate::total).reversed()).thenComparingLong(Candidate::id));
            Candidate chosen = null;
            if (pick >= 0) { long pid = engs.get(pick).id(); for (Candidate c : table) if (c.id() == pid) chosen = c; }
            return new Decision(chosen, table);
        }

        public void onAssigned(long engineerId) { lastId = engineerId; }
    }

    // ----- SPARE CAPACITY ----------------------------------------------------------------------------------
    public static final class SpareCapacity implements Strategy {
        private final Map<Long, Long> lastSeq = new HashMap<>();
        private long seq = 0;
        public String id() { return "SPARE_CAPACITY"; }
        public String label() { return "Most spare capacity"; }
        public String description() { return "Pick the eligible agent with the most free slots; ties go to whoever waited longest. Matches Zendesk's documented omnichannel behaviour."; }

        public Decision choose(String team, int severity, int escalation, List<EngineerView> engs) {
            List<String> reasons = eligibility(team, escalation, engs);
            List<Candidate> table = new ArrayList<>();
            for (int i = 0; i < engs.size(); i++) {
                EngineerView e = engs.get(i);
                table.add(cand(e, reasons.get(i), reasons.get(i) == null ? e.capacity() - e.load() : 0));
            }
            table.sort(Comparator.comparing(Candidate::eligible).reversed()
                    .thenComparing(Comparator.comparingDouble(Candidate::total).reversed())
                    .thenComparingLong(c -> lastSeq.getOrDefault(c.id(), 0L))
                    .thenComparingLong(Candidate::id));
            Candidate best = !table.isEmpty() && table.get(0).eligible() ? table.get(0) : null;
            return new Decision(best, table);
        }
        public void onAssigned(long engineerId) { lastSeq.put(engineerId, ++seq); }
    }

    // ----- SMART (this project's greedy scorer) ----------------------------------------------------------------
    public static final class Smart implements Strategy {
        private final boolean protectSeniors;
        public Smart() { this(true); }
        public Smart(boolean protectSeniors) { this.protectSeniors = protectSeniors; }
        public String id() { return protectSeniors ? "SMART" : "SMART_OPEN"; }
        public String label() { return protectSeniors ? "Smart score (greedy)" : "Smart score, seniors not reserved"; }
        public String description() { return "Greedy scorer: skill 40 + free workload 25 + free capacity 15 + availability 10 + experience 10-20 (+senior bonus). Reserves seniors for escalations."; }
        public Decision choose(String team, int severity, int escalation, List<EngineerView> engs) { return GreedyAssigner.choose(team, severity, escalation, engs, protectSeniors); }
    }
}
