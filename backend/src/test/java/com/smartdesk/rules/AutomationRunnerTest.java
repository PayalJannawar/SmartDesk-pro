package com.smartdesk.rules;

import static org.junit.jupiter.api.Assertions.*;

import com.smartdesk.event.TicketSnapshot;
import java.util.*;
import org.junit.jupiter.api.Test;

class AutomationRunnerTest {
    static Condition c(String f, String o, String v) { return new Condition(f, o, v); }

    final Map<Long, TicketSnapshot> store = new LinkedHashMap<>();

    void ticket(long id, String status, double solvedAgeMin) {
        store.put(id, new TicketSnapshot(id, "INC-" + (1000 + id), "t", status, "Normal", 3, "Incident", "APP", "svc", "WEB", Set.of(),
                1L, null, null, 0, false, 100, solvedAgeMin));
    }

    final RuleEngine.ActionExecutor close = (r, a, t) -> {
        TicketSnapshot o = store.get(t.id());
        store.put(t.id(), new TicketSnapshot(o.id(), o.code(), o.title(), "Closed", o.priority(), o.severity(), o.type(), o.team(), o.service(),
                o.source(), o.tags(), o.customerId(), o.engineerId(), o.engineerName(), o.escalationLevel(), o.slaBreached(), o.ageMin(), o.solvedAgeMin()));
        return "closed";
    };

    final Rule closeSolved = new Rule(1L, "close", Rule.AUTOMATION, List.of(), List.of(c("status", "is", "Solved"), c("hours_since_solved", "greater_than", "96")),
            List.of(), List.of(new Action("CLOSE", "")), true, 1);

    List<Long> ids() { return new ArrayList<>(store.keySet()); }

    @Test
    void matchesOnlyTicketsOlderThanTheThreshold() {
        ticket(1, "Solved", 97 * 60);
        ticket(2, "Solved", 10 * 60);
        ticket(3, "Open", 0);
        var rep = AutomationRunner.run(List.of(closeSolved), ids(), store::get, close, (r, t, x) -> {}, AutomationRunner.Limits.defaults(), false);
        assertEquals(1, rep.matched());
        assertEquals("Closed", store.get(1L).status());
        assertEquals("Solved", store.get(2L).status());
    }

    @Test
    void secondRunDoesNothingBecauseTheRuleCancelledItsOwnCondition() {
        ticket(1, "Solved", 97 * 60);
        AutomationRunner.run(List.of(closeSolved), ids(), store::get, close, (r, t, x) -> {}, AutomationRunner.Limits.defaults(), false);
        var again = AutomationRunner.run(List.of(closeSolved), ids(), store::get, close, (r, t, x) -> {}, AutomationRunner.Limits.defaults(), false);
        assertEquals(0, again.matched());
    }

    @Test
    void dryRunReportsButChangesNothing() {
        ticket(1, "Solved", 97 * 60);
        var rep = AutomationRunner.run(List.of(closeSolved), ids(), store::get, close, (r, t, x) -> { throw new AssertionError("listener called"); },
                AutomationRunner.Limits.defaults(), true);
        assertEquals(1, rep.matched());
        assertEquals(0, rep.applied());
        assertEquals("Solved", store.get(1L).status());
    }

    @Test
    void updateLimitStopsTheRunAndSaysSo() {
        for (long i = 1; i <= 5; i++) ticket(i, "Solved", 100 * 60);
        var rep = AutomationRunner.run(List.of(closeSolved), ids(), store::get, close, (r, t, x) -> {}, new AutomationRunner.Limits(1000, 2), false);
        assertEquals(2, rep.applied());
        assertTrue(rep.truncated());
        long closed = store.values().stream().filter(t -> t.status().equals("Closed")).count();
        assertEquals(2L, closed);
    }

    @Test
    void perRuleMatchLimitTruncates() {
        for (long i = 1; i <= 5; i++) ticket(i, "Solved", 100 * 60);
        var rep = AutomationRunner.run(List.of(closeSolved), ids(), store::get, close, (r, t, x) -> {}, new AutomationRunner.Limits(3, 100), false);
        assertEquals(3, rep.matched());
        assertTrue(rep.truncated());
    }
}
