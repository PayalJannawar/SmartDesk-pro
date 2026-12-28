package com.smartdesk.web;

import com.smartdesk.event.EventType;
import com.smartdesk.rules.*;
import com.smartdesk.service.RuleService;
import java.util.*;
import org.springframework.web.bind.annotation.*;

/** Admin: manage business rules (triggers and automations), preview them on a ticket, run automations on demand. */
@RestController
@RequestMapping("/api/admin/rules")
public class RuleController {
    private final RuleService rules;

    public RuleController(RuleService rules) { this.rules = rules; }

    public record RuleRequest(String name, String kind, List<String> events, List<Condition> all, List<Condition> any,
                              List<Action> actions, Boolean active, Integer position) {
        Rule toRule(Long id) {
            return new Rule(id, name, kind, events, all, any, actions, active == null || active, position == null ? 0 : position);
        }
    }

    public record DryRunRequest(Long ticketId, String event) {}
    public record RunRequest(Boolean dryRun) {}

    @GetMapping
    public List<RuleService.RuleView> list() { return rules.views(); }

    /** Everything the rule editor needs to build its dropdowns. */
    @GetMapping("/meta")
    public Map<String, Object> meta() {
        List<Map<String, Object>> fields = new ArrayList<>();
        for (Field f : Field.values()) {
            List<String> ops = new ArrayList<>();
            for (Op o : Op.allowedFor(f.kind)) ops.add(o.key);
            fields.add(Map.of("key", f.key, "kind", f.kind.name(), "timeBased", f.timeBased(), "ops", ops));
        }
        List<String> events = new ArrayList<>();
        for (EventType t : EventType.values()) if (!RuleValidator.NOT_TICKET_EVENTS.contains(t)) events.add(t.name());
        List<String> actions = new ArrayList<>();
        for (ActionType a : ActionType.values()) actions.add(a.name());
        return Map.of("fields", fields, "events", events, "actions", actions, "priorities", List.of("Urgent", "High", "Normal", "Low"));
    }

    @PostMapping
    public RuleService.RuleView create(@RequestBody RuleRequest r) { return rules.create(r.toRule(null)); }

    @PutMapping("/{id}")
    public RuleService.RuleView update(@PathVariable Long id, @RequestBody RuleRequest r) { return rules.update(id, r.toRule(id)); }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id) {
        rules.delete(id);
        return Map.of("deleted", id);
    }

    @PostMapping("/{id}/toggle")
    public RuleService.RuleView toggle(@PathVariable Long id) { return rules.toggle(id); }

    /** "What would happen to this ticket?" - nothing is changed. */
    @PostMapping("/dry-run")
    public List<RuleEngine.Evaluation> dryRun(@RequestBody DryRunRequest r) {
        if (r.ticketId() == null) throw new IllegalArgumentException("ticketId is required");
        EventType ev;
        try {
            ev = r.event() == null || r.event().isBlank() ? EventType.TICKET_UPDATED : EventType.valueOf(r.event());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("unknown event " + r.event());
        }
        return rules.dryRun(r.ticketId(), ev);
    }

    @PostMapping("/run-automations")
    public AutomationRunner.Report run(@RequestBody(required = false) RunRequest r) {
        return rules.runAutomations(r != null && Boolean.TRUE.equals(r.dryRun()));
    }
}
