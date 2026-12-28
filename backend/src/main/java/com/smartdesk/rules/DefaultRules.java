package com.smartdesk.rules;

import java.util.List;

/** The rules a fresh installation starts with. In the bank template these are the "bank rules"; another business edits or replaces them. */
public final class DefaultRules {
    private DefaultRules() {}

    private static Condition c(String f, String o, String v) { return new Condition(f, o, v); }
    private static Action a(String t, String v) { return new Action(t, v); }

    public static List<Rule> all() {
        return List.of(
                new Rule(null, "Tag security tickets for review", Rule.TRIGGER, List.of("TICKET_CREATED"),
                        List.of(c("team", "is", "SECURITY"), c("tags", "not_contains", "security-review")), List.of(),
                        List.of(a("ADD_TAG", "security-review"), a("NOTIFY_ADMIN", "Security ticket needs review")), true, 10),
                new Rule(null, "Tag tickets raised by monitoring", Rule.TRIGGER, List.of("TICKET_CREATED"),
                        List.of(c("source", "is", "MONITORING"), c("tags", "not_contains", "auto-detected")), List.of(),
                        List.of(a("ADD_TAG", "auto-detected")), true, 20),
                new Rule(null, "Escalated twice: make it Urgent", Rule.TRIGGER, List.of("TICKET_ESCALATED"),
                        List.of(c("escalation_level", "greater_than", "1"), c("priority", "is_not", "Urgent")), List.of(),
                        List.of(a("SET_PRIORITY", "Urgent"), a("ADD_TAG", "double-escalated")), true, 30),
                new Rule(null, "Close tickets 96 hours after they were solved", Rule.AUTOMATION, List.of(),
                        List.of(c("status", "is", "Solved"), c("hours_since_solved", "greater_than", "96")), List.of(),
                        List.of(a("CLOSE", "")), true, 100),
                new Rule(null, "Flag tickets waiting on the customer for over 24 hours", Rule.AUTOMATION, List.of(),
                        List.of(c("status", "is", "Pending"), c("hours_since_created", "greater_than", "24"), c("tags", "not_contains", "stale-pending")), List.of(),
                        List.of(a("ADD_TAG", "stale-pending"), a("NOTIFY_ADMIN", "A pending ticket has been waiting on the customer for over 24 hours")), true, 110));
    }
}
