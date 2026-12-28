package com.smartdesk.rules;

import com.smartdesk.event.EventType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Rejects rules that are malformed, meaningless or dangerous BEFORE they are saved. Returns every problem, not just the first. */
public final class RuleValidator {
    static final Pattern TAG = Pattern.compile("[a-z0-9_-]{1,30}");
    static final Set<String> PRIORITIES = Set.of("urgent", "high", "normal", "low");
    static final Set<String> HOLDS = Set.of("CUSTOMER", "THIRD_PARTY", "NONE");
    public static final Set<EventType> NOT_TICKET_EVENTS = Set.of(EventType.SETTINGS_CHANGED, EventType.REDISPATCHED, EventType.CLOCK_TICK);

    public static List<String> validate(Rule r) {
        List<String> errors = new ArrayList<>();
        if (r.name() == null || r.name().isBlank()) errors.add("name is required");
        else if (r.name().length() > 120) errors.add("name must be at most 120 characters");
        if (!r.isTrigger() && !r.isAutomation()) {
            errors.add("kind must be TRIGGER or AUTOMATION");
            return errors;
        }
        if (r.all().size() > 10 || r.any().size() > 10) errors.add("at most 10 conditions per list");
        if (r.actions().isEmpty()) errors.add("at least one action is required");
        if (r.actions().size() > 10) errors.add("at most 10 actions");

        for (Condition c : r.all()) checkCondition(c, r, errors);
        for (Condition c : r.any()) checkCondition(c, r, errors);
        for (Action a : r.actions()) checkAction(a, errors);

        if (r.isTrigger()) {
            if (r.events().isEmpty()) errors.add("a trigger needs at least one event to listen to");
            for (String e : r.events()) {
                try {
                    if (NOT_TICKET_EVENTS.contains(EventType.valueOf(e))) errors.add("event " + e + " has no ticket");
                } catch (IllegalArgumentException ex) {
                    errors.add("unknown event " + e);
                }
            }
        } else {
            boolean timeInAll = r.all().stream().map(c -> Field.byKey(c.field())).anyMatch(f -> f != null && f.timeBased());
            if (!timeInAll) errors.add("an automation needs at least one time condition (hours_since_...) in the 'all' list");
            if (!selfCancelling(r)) errors.add("an automation must cancel its own condition (e.g. add a tag it tests for with 'tags not_contains', "
                    + "or close a solved ticket) or test 'hours_since_... is N', otherwise it would fire again on every run");
        }
        return errors;
    }

    private static void checkCondition(Condition c, Rule r, List<String> errors) {
        Field f = Field.byKey(c.field());
        Op op = Op.byKey(c.op());
        if (f == null) { errors.add("unknown condition field '" + c.field() + "'"); return; }
        if (op == null) { errors.add("unknown operator '" + c.op() + "'"); return; }
        if (!List.of(Op.allowedFor(f.kind)).contains(op)) errors.add("operator '" + op.key + "' cannot be used with '" + f.key + "'");
        if (f.timeBased() && r.isTrigger()) errors.add("'" + f.key + "' is time based - only automations can use it");
        String v = c.value() == null ? "" : c.value().trim();
        if (v.isEmpty()) { errors.add("condition on '" + f.key + "' needs a value"); return; }
        if (f.kind == Field.Kind.NUMBER || f.kind == Field.Kind.HOURS) {
            try { if (Double.parseDouble(v) < 0) errors.add("'" + f.key + "' needs a number >= 0"); }
            catch (NumberFormatException e) { errors.add("'" + f.key + "' needs a number, got '" + v + "'"); }
        }
        if (f.kind == Field.Kind.BOOL && !v.equalsIgnoreCase("true") && !v.equalsIgnoreCase("false")) errors.add("'" + f.key + "' needs true or false");
        if (f == Field.TAGS && !TAG.matcher(v.toLowerCase(Locale.ROOT)).matches()) errors.add("tag '" + v + "' must be lower case letters, digits, - or _");
    }

    private static void checkAction(Action a, List<String> errors) {
        ActionType t = ActionType.byKey(a.type());
        if (t == null) { errors.add("unknown action '" + a.type() + "'"); return; }
        String v = a.value() == null ? "" : a.value().trim();
        switch (t) {
            case SET_PRIORITY -> { if (!PRIORITIES.contains(v.toLowerCase(Locale.ROOT))) errors.add("SET_PRIORITY needs Urgent, High, Normal or Low"); }
            case ADD_TAG, REMOVE_TAG -> { if (!TAG.matcher(v.toLowerCase(Locale.ROOT)).matches()) errors.add(t + " needs a tag of lower case letters, digits, - or _ (max 30)"); }
            case SET_TEAM -> { if (v.isEmpty() || v.length() > 40) errors.add("SET_TEAM needs a team name (max 40 characters)"); }
            case SET_HOLD -> { if (!HOLDS.contains(v.toUpperCase(Locale.ROOT))) errors.add("SET_HOLD needs CUSTOMER, THIRD_PARTY or NONE"); }
            case NOTIFY_ADMIN -> { if (v.isEmpty() || v.length() > 200) errors.add("NOTIFY_ADMIN needs a message (max 200 characters)"); }
            case ESCALATE -> { if (v.length() > 200) errors.add("ESCALATE reason must be at most 200 characters"); }
            case CLOSE -> { }
        }
    }

    /**
     * Does running the rule once make the rule's own conditions false for that ticket? (Zendesk requires this of automations,
     * otherwise the ticket would match again at every run.) Also accepted: an exact "hours_since_x is N" - it matches during one hour only.
     */
    static boolean selfCancelling(Rule r) {
        for (Condition c : r.all()) {
            Field f = Field.byKey(c.field());
            if (f != null && f.timeBased() && Op.byKey(c.op()) == Op.IS) return true;
            for (Action a : r.actions()) if (nullifies(c, a)) return true;
        }
        return false;
    }

    static boolean nullifies(Condition c, Action a) {
        Field f = Field.byKey(c.field());
        Op op = Op.byKey(c.op());
        ActionType t = ActionType.byKey(a.type());
        if (f == null || op == null || t == null) return false;
        String cv = norm(c.value()), av = norm(a.value());
        switch (f) {
            case TAGS:
                return (t == ActionType.ADD_TAG && op == Op.NOT_CONTAINS && cv.equals(av))
                        || (t == ActionType.REMOVE_TAG && op == Op.CONTAINS && cv.equals(av));
            case PRIORITY:
                if (t != ActionType.SET_PRIORITY) return false;
                return (op == Op.IS && !cv.equals(av)) || (op == Op.IS_NOT && cv.equals(av));
            case STATUS:
                if (t == ActionType.CLOSE) return op == Op.IS && cv.equals("solved");
                if (t == ActionType.SET_HOLD) {
                    String target = av.equals("customer") ? "pending" : av.equals("third_party") ? "on-hold" : null;
                    return target != null && op == Op.IS && !cv.equals(target);
                }
                return false;
            case TEAM:
                return t == ActionType.SET_TEAM && ((op == Op.IS && !cv.equals(av)) || (op == Op.IS_NOT && cv.equals(av)));
            default:
                return false;
        }
    }

    private static String norm(String s) { return s == null ? "" : s.trim().toLowerCase(Locale.ROOT); }
}
