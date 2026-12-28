package com.smartdesk.rules;

import static org.junit.jupiter.api.Assertions.*;

import com.smartdesk.event.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class RuleEngineTest {
    static Condition c(String f, String o, String v) { return new Condition(f, o, v); }

    static Rule trigger(Long id, String name, int pos, List<Condition> all, List<Condition> any, List<Action> actions, String... events) {
        return new Rule(id, name, Rule.TRIGGER, List.of(events), all, any, actions, true, pos);
    }

    /** In-memory ticket store whose executor really changes the ticket, like the engine does. */
    static class Store implements RuleEngine.SnapshotSource, RuleEngine.ActionExecutor {
        TicketSnapshot t;
        final List<String> log = new ArrayList<>();
        Store(TicketSnapshot t) { this.t = t; }
        public TicketSnapshot load(long id) { return t; }
        public String apply(Rule r, Action a, TicketSnapshot cur) {
            log.add(r.name() + ":" + a.type() + ":" + a.value());
            Set<String> tags = new HashSet<>(t.tags());
            String pr = t.priority();
            if (a.type().equals("ADD_TAG")) tags.add(a.value());
            if (a.type().equals("REMOVE_TAG")) tags.remove(a.value());
            if (a.type().equals("SET_PRIORITY")) pr = a.value();
            t = new TicketSnapshot(t.id(), t.code(), t.title(), t.status(), pr, t.severity(), t.type(), t.team(), t.service(), t.source(), tags,
                    t.customerId(), t.engineerId(), t.engineerName(), t.escalationLevel(), t.slaBreached(), t.ageMin(), t.solvedAgeMin());
            return "ok";
        }
    }

    @Test
    void textNumberSetAndBoolConditions() {
        TicketSnapshot t = Tickets.with("Open", "High", "SECURITY", "WEB", Set.of("vip"), 2, 0, -1);
        assertTrue(RuleEngine.evaluate(c("team", "is", "security"), t).passed());           // case-insensitive
        assertFalse(RuleEngine.evaluate(c("team", "is_not", "SECURITY"), t).passed());
        assertTrue(RuleEngine.evaluate(c("title", "contains", "login"), t).passed());
        assertTrue(RuleEngine.evaluate(c("tags", "contains", "vip"), t).passed());
        assertTrue(RuleEngine.evaluate(c("tags", "not_contains", "other"), t).passed());
        assertTrue(RuleEngine.evaluate(c("escalation_level", "greater_than", "1"), t).passed());
        assertFalse(RuleEngine.evaluate(c("escalation_level", "less_than", "2"), t).passed());
        assertTrue(RuleEngine.evaluate(c("assigned", "is", "false"), t).passed());
    }

    @Test
    void conditionOnNonexistentValueIsFalseEvenForNegations() {
        TicketSnapshot open = Tickets.base();                                  // not solved: hours_since_solved does not exist
        assertFalse(RuleEngine.evaluate(c("hours_since_solved", "greater_than", "1"), open).passed());
        assertFalse(RuleEngine.evaluate(c("hours_since_solved", "less_than", "1"), open).passed());
    }

    @Test
    void allAndAnyAreCombined() {
        TicketSnapshot t = Tickets.with("Open", "Urgent", "APP", "MONITORING", Set.of(), 0, 0, -1);
        Rule r = trigger(1L, "r", 1, List.of(c("status", "is", "Open")), List.of(c("source", "is", "EMAIL"), c("priority", "is", "Urgent")), List.of(), "TICKET_CREATED");
        assertTrue(RuleEngine.matches(r, t));
        Rule r2 = trigger(2L, "r2", 1, List.of(c("status", "is", "Open")), List.of(c("source", "is", "EMAIL")), List.of(), "TICKET_CREATED");
        assertFalse(RuleEngine.matches(r2, t));
    }

    @Test
    void rulesRunInPositionOrderAndSeeEarlierChanges() {
        Store s = new Store(Tickets.base());
        Rule second = trigger(2L, "second", 20, List.of(c("tags", "contains", "a")), List.of(), List.of(new Action("ADD_TAG", "b")), "TICKET_CREATED");
        Rule first = trigger(1L, "first", 10, List.of(), List.of(), List.of(new Action("ADD_TAG", "a")), "TICKET_CREATED");
        int fired = RuleEngine.onEvent(TicketEvent.of(EventType.TICKET_CREATED, s.t), Tickets.ctx(), List.of(second, first), s, s, (r, t, res) -> {});
        assertEquals(2, fired);
        assertEquals(List.of("first:ADD_TAG:a", "second:ADD_TAG:b"), s.log);
    }

    @Test
    void onlyRulesListeningToTheEventFire() {
        Store s = new Store(Tickets.base());
        Rule r = trigger(1L, "r", 1, List.of(), List.of(), List.of(new Action("ADD_TAG", "x")), "TICKET_SOLVED");
        assertEquals(0, RuleEngine.onEvent(TicketEvent.of(EventType.TICKET_CREATED, s.t), Tickets.ctx(), List.of(r), s, s, (a, b, d) -> {}));
    }

    @Test
    void inactiveRulesAndAutomationsDoNotFireOnEvents() {
        Store s = new Store(Tickets.base());
        Rule off = new Rule(1L, "off", Rule.TRIGGER, List.of("TICKET_CREATED"), List.of(), List.of(), List.of(new Action("ADD_TAG", "x")), false, 1);
        Rule auto = new Rule(2L, "auto", Rule.AUTOMATION, List.of("TICKET_CREATED"), List.of(), List.of(), List.of(new Action("ADD_TAG", "y")), true, 2);
        assertEquals(0, RuleEngine.onEvent(TicketEvent.of(EventType.TICKET_CREATED, s.t), Tickets.ctx(), List.of(off, auto), s, s, (a, b, d) -> {}));
    }

    @Test
    void failingActionDoesNotStopTheNextAction() {
        Store s = new Store(Tickets.base());
        RuleEngine.ActionExecutor ex = (r, a, t) -> { if (a.type().equals("CLOSE")) throw new IllegalStateException("nope"); return s.apply(r, a, t); };
        Rule r = trigger(1L, "r", 1, List.of(), List.of(), List.of(new Action("CLOSE", ""), new Action("ADD_TAG", "x")), "TICKET_CREATED");
        List<List<String>> results = new ArrayList<>();
        RuleEngine.onEvent(TicketEvent.of(EventType.TICKET_CREATED, s.t), Tickets.ctx(), List.of(r), s, ex, (a, b, d) -> results.add(d));
        assertEquals("CLOSE failed: nope", results.get(0).get(0));
        assertEquals("ok", results.get(0).get(1));
    }

    @Test
    void dryRunExplainsWithoutChangingAnything() {
        Rule r = trigger(1L, "r", 1, List.of(c("team", "is", "SECURITY")), List.of(), List.of(new Action("ADD_TAG", "x")), "TICKET_CREATED");
        List<RuleEngine.Evaluation> ev = RuleEngine.dryRun(List.of(r), Tickets.base(), EventType.TICKET_CREATED);
        assertFalse(ev.get(0).matched());
        assertFalse(ev.get(0).conditions().get(0).passed());
        assertEquals("APP", ev.get(0).conditions().get(0).actual());
        List<RuleEngine.Evaluation> other = RuleEngine.dryRun(List.of(r), Tickets.with("Open", "Normal", "SECURITY", "WEB", Set.of(), 0, 0, -1), EventType.TICKET_SOLVED);
        assertFalse(other.get(0).eventMatches());
    }

    @Test
    void loopProtectionRuleFiresOncePerTicketPerChainAndBusStaysFinite() {
        // A rule that reacts to TICKET_UPDATED and whose action publishes TICKET_UPDATED again would loop forever.
        EventBus bus = new EventBus();
        Store s = new Store(Tickets.base());
        Rule r = trigger(1L, "touch", 1, List.of(), List.of(), List.of(new Action("SET_PRIORITY", "High")), "TICKET_UPDATED");
        int[] fired = {0};
        RuleEngine.ActionExecutor ex = (rule, a, t) -> {
            String res = s.apply(rule, a, t);
            bus.publish(TicketEvent.of(EventType.TICKET_UPDATED, s.t));      // the action itself raises an update event
            return res;
        };
        bus.subscribe("rules", (e, c) -> RuleEngine.onEvent(e, c, List.of(r), s, ex, (a, b, d) -> fired[0]++));
        bus.publish(TicketEvent.of(EventType.TICKET_UPDATED, s.t));
        assertEquals(1, fired[0]);
        assertEquals(0, bus.dropped());                                       // stopped by the rule guard, not by the depth cap
        bus.publish(TicketEvent.of(EventType.TICKET_UPDATED, s.t));           // a NEW chain may fire it again
        assertEquals(2, fired[0]);
    }
}
