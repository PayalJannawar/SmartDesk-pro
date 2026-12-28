package com.smartdesk.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class DefaultRulesTest {
    @Test
    void everyDefaultRuleIsValid() {
        for (Rule r : DefaultRules.all()) assertEquals(List.of(), RuleValidator.validate(r), r.name());
    }

    @Test
    void defaultsHaveUniquePositions() {
        long distinct = DefaultRules.all().stream().map(Rule::position).distinct().count();
        assertEquals(DefaultRules.all().size(), (int) distinct);
    }
}
