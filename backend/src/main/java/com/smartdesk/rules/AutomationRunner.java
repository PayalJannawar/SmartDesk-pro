package com.smartdesk.rules;

import com.smartdesk.event.TicketSnapshot;
import java.util.ArrayList;
import java.util.List;

/**
 * Time based rules (Zendesk "automations"): run on a schedule over many tickets, not on an event.
 * Zendesk documents limits per run (tickets per run, updates per run); the limits here are my own defaults and are
 * configurable. When a limit is hit the run stops and the report says so - the remaining tickets are picked up by the next run,
 * which is safe because an automation must cancel its own condition (see RuleValidator).
 */
public final class AutomationRunner {
    public record Limits(int maxMatchesPerRule, int maxUpdatesPerRun) {
        public static Limits defaults() { return new Limits(1000, 100); }
    }

    public record Match(String rule, long ticketId, String code, List<String> results) {}

    public record Report(int rulesEvaluated, int ticketsChecked, int matched, int applied, boolean truncated,
                         boolean dryRun, List<Match> matches) {}

    public static Report run(List<Rule> rules, List<Long> candidateIds, RuleEngine.SnapshotSource source,
                             RuleEngine.ActionExecutor executor, RuleEngine.FireListener listener, Limits limits, boolean dryRun) {
        List<Match> matches = new ArrayList<>();
        int rulesEvaluated = 0, checked = 0, matched = 0, applied = 0;
        boolean truncated = false;
        outer:
        for (Rule r : RuleEngine.sorted(rules)) {
            if (!r.active() || !r.isAutomation()) continue;
            rulesEvaluated++;
            int matchedForRule = 0;
            for (long id : candidateIds) {
                TicketSnapshot t = source.load(id);                         // fresh: an earlier automation may have changed it
                if (t == null) continue;
                checked++;
                if (!RuleEngine.matches(r, t)) continue;
                if (matchedForRule >= limits.maxMatchesPerRule()) { truncated = true; break; }
                if (!dryRun && applied >= limits.maxUpdatesPerRun()) { truncated = true; break outer; }
                matchedForRule++;
                matched++;
                List<String> results;
                if (dryRun) {
                    results = new ArrayList<>();
                    for (Action a : r.actions()) results.add("would " + a.type() + (a.value() == null || a.value().isBlank() ? "" : " " + a.value()));
                } else {
                    results = RuleEngine.runActions(r, t, executor);
                    listener.fired(r, t, results);
                    applied++;
                }
                matches.add(new Match(r.name(), t.id(), t.code(), results));
            }
        }
        return new Report(rulesEvaluated, checked, matched, applied, truncated, dryRun, matches);
    }
}
