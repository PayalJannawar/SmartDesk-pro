package com.smartdesk.rules;

import com.smartdesk.event.EventContext;
import com.smartdesk.event.EventType;
import com.smartdesk.event.TicketEvent;
import com.smartdesk.event.TicketSnapshot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Evaluates rules against ticket snapshots. Pure Java, no database, no Spring.
 *
 * Triggers (event driven, like Zendesk triggers):
 *   an event arrives -> for each active trigger listening to that event type, in position order:
 *   re-read the ticket (earlier rules may have changed it), test the conditions, run the actions.
 *
 * LOOP PROTECTION (my own design - Zendesk does not document how it does this):
 *   actions change the ticket, which publishes new events, which can make triggers fire again.
 *   (1) Within one causal chain a rule fires AT MOST ONCE per ticket  (EventContext.firstTime)
 *   (2) the bus drops events deeper than its max depth.
 *   Rules only ever act on the ticket of the event that triggered them, so a chain can fire at most
 *   (number of rules) times - it always terminates, even for rules that contradict each other.
 */
public final class RuleEngine {

    /** Reads the CURRENT state of a ticket (null if it no longer exists). */
    public interface SnapshotSource { TicketSnapshot load(long ticketId); }

    /** Applies one action to a ticket and returns a short human description of what happened (or why it was skipped). */
    public interface ActionExecutor { String apply(Rule rule, Action action, TicketSnapshot ticket) throws Exception; }

    /** Called after a rule has fired, with the description of every action. */
    public interface FireListener { void fired(Rule rule, TicketSnapshot ticket, List<String> actionResults); }

    public record ConditionResult(Condition condition, String actual, boolean passed) {}

    public record Evaluation(Long ruleId, String ruleName, String kind, boolean matched, boolean eventMatches,
                             List<ConditionResult> conditions, List<Action> actions) {}

    // ---------------------------------------------------------------------------------------------- conditions

    public static ConditionResult evaluate(Condition c, TicketSnapshot t) {
        Field f = Field.byKey(c.field());
        Op op = Op.byKey(c.op());
        if (f == null || op == null) return new ConditionResult(c, "?", false);
        Object actual = f.read(t);
        if (actual == null) return new ConditionResult(c, "(none yet)", false);   // value does not exist -> condition is false
        String want = c.value() == null ? "" : c.value().trim().toLowerCase(Locale.ROOT);
        boolean ok = switch (f.kind) {
            case TEXT -> {
                String have = String.valueOf(actual).toLowerCase(Locale.ROOT);
                yield switch (op) {
                    case IS -> have.equals(want);
                    case IS_NOT -> !have.equals(want);
                    case CONTAINS -> have.contains(want);
                    case NOT_CONTAINS -> !have.contains(want);
                    default -> false;
                };
            }
            case SET -> {
                @SuppressWarnings("unchecked") Set<String> have = (Set<String>) actual;
                boolean in = have.contains(want);
                yield op == Op.CONTAINS ? in : op == Op.NOT_CONTAINS && !in;
            }
            case BOOL -> op == Op.IS && String.valueOf(actual).equals(want);
            case NUMBER -> compare((Double) actual, want, op, false);
            case HOURS -> compare((Double) actual, want, op, true);
        };
        return new ConditionResult(c, show(actual), ok);
    }

    private static boolean compare(double have, String want, Op op, boolean hourBucket) {
        double w;
        try { w = Double.parseDouble(want); } catch (NumberFormatException e) { return false; }
        return switch (op) {
            case IS -> hourBucket ? have >= w && have < w + 1 : have == w;     // "is 24" on an hour field = during hour 24
            case GREATER_THAN -> have > w;
            case LESS_THAN -> have < w;
            default -> false;
        };
    }

    private static String show(Object o) {
        if (o instanceof Double d) return d == Math.rint(d) ? String.valueOf(d.longValue()) : String.format(Locale.ROOT, "%.2f", d);
        return String.valueOf(o);
    }

    public static boolean matches(Rule r, TicketSnapshot t) {
        for (Condition c : r.all()) if (!evaluate(c, t).passed()) return false;
        if (r.any().isEmpty()) return true;
        for (Condition c : r.any()) if (evaluate(c, t).passed()) return true;
        return false;
    }

    /** Explains a rule for one ticket without running anything (used by the dry-run screen). */
    public static Evaluation explain(Rule r, TicketSnapshot t, EventType event) {
        List<ConditionResult> results = new ArrayList<>();
        for (Condition c : r.all()) results.add(evaluate(c, t));
        for (Condition c : r.any()) results.add(evaluate(c, t));
        boolean eventOk = r.isAutomation() || event == null || r.events().contains(event.name());
        return new Evaluation(r.id(), r.name(), r.kind(), matches(r, t) && eventOk, eventOk, results, r.actions());
    }

    public static List<Evaluation> dryRun(List<Rule> rules, TicketSnapshot t, EventType event) {
        List<Evaluation> out = new ArrayList<>();
        for (Rule r : sorted(rules)) if (r.active()) out.add(explain(r, t, event));
        return out;
    }

    // ---------------------------------------------------------------------------------------------- triggers

    /** Handles one event. Returns how many rules fired. */
    public static int onEvent(TicketEvent ev, EventContext ctx, List<Rule> rules, SnapshotSource source,
                              ActionExecutor executor, FireListener listener) {
        if (ev.ticket() == null) return 0;                                   // engine-wide events have no ticket
        int fired = 0;
        for (Rule r : sorted(rules)) {
            if (!r.active() || !r.isTrigger() || !r.events().contains(ev.type().name())) continue;
            TicketSnapshot fresh = source.load(ev.ticketId());               // earlier rules may have changed it
            if (fresh == null) break;
            if (!matches(r, fresh)) continue;
            if (!ctx.firstTime(r.key() + ":" + ev.ticketId())) continue;     // loop protection (1)
            listener.fired(r, fresh, runActions(r, fresh, executor));
            fired++;
        }
        return fired;
    }

    static List<String> runActions(Rule r, TicketSnapshot t, ActionExecutor executor) {
        List<String> results = new ArrayList<>();
        for (Action a : r.actions()) {
            try {
                results.add(executor.apply(r, a, t));
            } catch (Exception e) {                                           // one failing action must not stop the others
                results.add(a.type() + " failed: " + e.getMessage());
            }
        }
        return results;
    }

    static List<Rule> sorted(List<Rule> rules) {
        List<Rule> s = new ArrayList<>(rules);
        s.sort(Comparator.comparingInt(Rule::position).thenComparing(r -> r.id() == null ? 0L : r.id()));
        return s;
    }
}
