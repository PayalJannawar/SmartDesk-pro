package com.smartdesk.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class RuleValidatorTest {
    static Condition c(String f, String o, String v) { return new Condition(f, o, v); }

    static Rule trig(List<Condition> all, List<Action> acts, String... ev) {
        return new Rule(null, "r", Rule.TRIGGER, List.of(ev), all, List.of(), acts, true, 1);
    }

    static Rule auto(List<Condition> all, List<Action> acts) {
        return new Rule(null, "a", Rule.AUTOMATION, List.of(), all, List.of(), acts, true, 1);
    }

    @Test
    void validTriggerPasses() {
        assertTrue(RuleValidator.validate(trig(List.of(c("team", "is", "SECURITY")), List.of(new Action("ADD_TAG", "sec")), "TICKET_CREATED")).isEmpty());
    }

    @Test
    void triggerNeedsEventsAndTicketEvents() {
        assertFalse(RuleValidator.validate(trig(List.of(), List.of(new Action("ADD_TAG", "x")))).isEmpty());
        assertFalse(RuleValidator.validate(trig(List.of(), List.of(new Action("ADD_TAG", "x")), "CLOCK_TICK")).isEmpty());
        assertFalse(RuleValidator.validate(trig(List.of(), List.of(new Action("ADD_TAG", "x")), "NOPE")).isEmpty());
    }

    @Test
    void triggersCannotUseTimeConditions() {
        assertFalse(RuleValidator.validate(trig(List.of(c("hours_since_created", "greater_than", "1")), List.of(new Action("ADD_TAG", "x")), "TICKET_CREATED")).isEmpty());
    }

    @Test
    void badFieldsOperatorsAndValuesAreRejected() {
        assertFalse(RuleValidator.validate(trig(List.of(c("nope", "is", "x")), List.of(new Action("ADD_TAG", "x")), "TICKET_CREATED")).isEmpty());
        assertFalse(RuleValidator.validate(trig(List.of(c("team", "greater_than", "1")), List.of(new Action("ADD_TAG", "x")), "TICKET_CREATED")).isEmpty());
        assertFalse(RuleValidator.validate(trig(List.of(c("severity", "is", "abc")), List.of(new Action("ADD_TAG", "x")), "TICKET_CREATED")).isEmpty());
        assertFalse(RuleValidator.validate(trig(List.of(), List.of(new Action("ADD_TAG", "Bad Tag!")), "TICKET_CREATED")).isEmpty());
        assertFalse(RuleValidator.validate(trig(List.of(), List.of(new Action("SET_PRIORITY", "Critical")), "TICKET_CREATED")).isEmpty());
        assertFalse(RuleValidator.validate(trig(List.of(), List.of(), "TICKET_CREATED")).isEmpty());
    }

    @Test
    void automationNeedsTimeConditionAndMustCancelItself() {
        // no time condition
        assertFalse(RuleValidator.validate(auto(List.of(c("status", "is", "Solved")), List.of(new Action("CLOSE", "")))).isEmpty());
        // time condition but would re-fire forever (adds a tag nobody checks)
        assertFalse(RuleValidator.validate(auto(List.of(c("hours_since_created", "greater_than", "24")), List.of(new Action("ADD_TAG", "late")))).isEmpty());
        // cancels itself with the tag guard
        assertTrue(RuleValidator.validate(auto(List.of(c("hours_since_created", "greater_than", "24"), c("tags", "not_contains", "late")),
                List.of(new Action("ADD_TAG", "late")))).isEmpty());
        // closing a solved ticket cancels "status is Solved"
        assertTrue(RuleValidator.validate(auto(List.of(c("status", "is", "Solved"), c("hours_since_solved", "greater_than", "96")), List.of(new Action("CLOSE", "")))).isEmpty());
        // exact hour bucket is accepted
        assertTrue(RuleValidator.validate(auto(List.of(c("hours_since_created", "is", "24")), List.of(new Action("NOTIFY_ADMIN", "hi")))).isEmpty());
    }

    @Test
    void tagGuardMustMatchTheTagThatIsAdded() {
        assertFalse(RuleValidator.validate(auto(List.of(c("hours_since_created", "greater_than", "24"), c("tags", "not_contains", "other")),
                List.of(new Action("ADD_TAG", "late")))).isEmpty());
    }
}
