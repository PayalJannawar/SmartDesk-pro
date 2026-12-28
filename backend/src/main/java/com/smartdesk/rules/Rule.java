package com.smartdesk.rules;

import java.util.List;

/**
 * A business rule. kind = TRIGGER (runs when one of {@code events} happens) or AUTOMATION (runs on a schedule over
 * all open/solved tickets). The ticket must satisfy EVERY condition in {@code all} and, if {@code any} is not empty,
 * AT LEAST ONE condition in {@code any}. Rules run in ascending {@code position}.
 */
public record Rule(Long id, String name, String kind, List<String> events, List<Condition> all, List<Condition> any,
                   List<Action> actions, boolean active, int position) {
    public static final String TRIGGER = "TRIGGER";
    public static final String AUTOMATION = "AUTOMATION";

    public Rule {
        events = events == null ? List.of() : List.copyOf(events);
        all = all == null ? List.of() : List.copyOf(all);
        any = any == null ? List.of() : List.copyOf(any);
        actions = actions == null ? List.of() : List.copyOf(actions);
    }

    public boolean isTrigger() { return TRIGGER.equals(kind); }
    public boolean isAutomation() { return AUTOMATION.equals(kind); }
    /** identity used for loop protection; falls back to the name for rules that are not saved yet (tests, dry-run) */
    public String key() { return id != null ? "#" + id : name; }
}
