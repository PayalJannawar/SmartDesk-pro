package com.smartdesk.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartdesk.event.EventContext;
import com.smartdesk.event.EventType;
import com.smartdesk.event.TicketEvent;
import com.smartdesk.event.TicketSnapshot;
import com.smartdesk.model.Incident;
import com.smartdesk.model.IncidentStatus;
import com.smartdesk.model.Role;
import com.smartdesk.model.RuleEntity;
import com.smartdesk.repo.IncidentRepository;
import com.smartdesk.repo.RuleRepository;
import com.smartdesk.rules.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Persistence and execution glue around the pure rules engine:
 *   - CRUD with validation (a rule that fails {@link RuleValidator} is never saved)
 *   - the trigger subscriber (called by the event bus, inside the engine lock)
 *   - the automation run (scheduled hourly, or "Run now" from the admin screen)
 *   - the action executor: every action goes through the engine's normal methods, so it is audited,
 *     re-prioritised and published like any human change.
 */
@Service
public class RuleService {
    private static final Logger log = LoggerFactory.getLogger(RuleService.class);
    private static final TypeReference<List<Condition>> CONDITIONS = new TypeReference<>() {};
    private static final TypeReference<List<Action>> ACTIONS = new TypeReference<>() {};

    public record RuleView(Rule rule, long fireCount, String lastFiredAt) {}

    private final RuleRepository repo;
    private final SmartDeskEngine engine;
    private final AuditService audit;
    private final Notifier notifier;
    private final IncidentRepository incidents;
    private final ObjectMapper json;
    private final AutomationRunner.Limits limits;
    private volatile List<Rule> cache;

    public RuleService(RuleRepository repo, SmartDeskEngine engine, AuditService audit, Notifier notifier, IncidentRepository incidents,
                       ObjectMapper json,
                       @Value("${smartdesk.automation.max-matches-per-rule:1000}") int maxMatches,
                       @Value("${smartdesk.automation.max-updates-per-run:100}") int maxUpdates) {
        this.repo = repo;
        this.engine = engine;
        this.audit = audit;
        this.notifier = notifier;
        this.incidents = incidents;
        this.json = json;
        this.limits = new AutomationRunner.Limits(maxMatches, maxUpdates);
    }

    // ===== reading =============================================================================

    /** Active and inactive rules in execution order. Cached; every change clears the cache. */
    public List<Rule> rules() {
        List<Rule> c = cache;
        if (c == null) {
            List<Rule> fresh = new ArrayList<>();
            for (RuleEntity e : repo.findAllByOrderByPositionAscIdAsc()) fresh.add(toRule(e));
            cache = c = List.copyOf(fresh);
        }
        return c;
    }

    public List<RuleView> views() {
        List<RuleView> out = new ArrayList<>();
        for (RuleEntity e : repo.findAllByOrderByPositionAscIdAsc())
            out.add(new RuleView(toRule(e), e.getFireCount(), e.getLastFiredAt() == null ? null : e.getLastFiredAt().toString()));
        return out;
    }

    // ===== writing =============================================================================

    public synchronized RuleView create(Rule r) {
        Rule clean = normalize(r);
        failIfInvalid(clean);
        RuleEntity e = new RuleEntity();
        fill(e, clean);
        e.setPosition(clean.position() > 0 ? clean.position() : nextPosition());
        e = repo.save(e);
        cache = null;
        return new RuleView(toRule(e), 0, null);
    }

    public synchronized RuleView update(Long id, Rule r) {
        RuleEntity e = repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown rule"));
        Rule clean = normalize(r);
        failIfInvalid(clean);
        fill(e, clean);
        e.setPosition(clean.position() > 0 ? clean.position() : e.getPosition());
        e = repo.save(e);
        cache = null;
        return new RuleView(toRule(e), e.getFireCount(), e.getLastFiredAt() == null ? null : e.getLastFiredAt().toString());
    }

    public synchronized void delete(Long id) {
        repo.deleteById(id);
        cache = null;
    }

    public synchronized RuleView toggle(Long id) {
        RuleEntity e = repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown rule"));
        e.setActive(!e.isActive());
        e = repo.save(e);
        cache = null;
        return new RuleView(toRule(e), e.getFireCount(), e.getLastFiredAt() == null ? null : e.getLastFiredAt().toString());
    }

    /** Installs the default rules into an empty rules table. Invalid defaults are skipped and logged, never installed. */
    public synchronized void seedDefaultsIfEmpty() {
        if (repo.count() > 0) return;
        for (Rule r : DefaultRules.all()) {
            List<String> errors = RuleValidator.validate(r);
            if (!errors.isEmpty()) { log.warn("default rule '{}' skipped: {}", r.name(), errors); continue; }
            RuleEntity e = new RuleEntity();
            fill(e, r);
            e.setPosition(r.position());
            repo.save(e);
        }
        cache = null;
    }

    private int nextPosition() {
        int max = 0;
        for (RuleEntity e : repo.findAll()) max = Math.max(max, e.getPosition());
        return max + 10;
    }

    private static Rule normalize(Rule r) {
        return new Rule(r.id(), r.name() == null ? null : r.name().trim(), r.kind() == null ? null : r.kind().trim().toUpperCase(Locale.ROOT),
                r.isAutomation() ? List.of() : r.events(), r.all(), r.any(), r.actions(), r.active(), r.position());
    }

    private static void failIfInvalid(Rule r) {
        List<String> errors = RuleValidator.validate(r);
        if (!errors.isEmpty()) throw new IllegalArgumentException(String.join("; ", errors));
    }

    // ===== running =============================================================================

    /** Event bus entry point (registered in CoreConfig). Runs inside the engine lock. */
    public void onEvent(TicketEvent event, EventContext ctx) {
        RuleEngine.onEvent(event, ctx, rules(), engine::snapshotOf, this::apply, this::record);
    }

    /** Which rules would fire for this ticket, and why / why not. Changes nothing. */
    public List<RuleEngine.Evaluation> dryRun(long ticketId, EventType event) {
        TicketSnapshot t = engine.snapshotOf(ticketId);
        if (t == null) throw new IllegalArgumentException("Unknown ticket");
        return RuleEngine.dryRun(rules(), t, event);
    }

    /** Runs every active automation over all tickets that are not closed. {@code dry} lists the matches without changing anything. */
    public AutomationRunner.Report runAutomations(boolean dry) {
        return engine.exclusive(() -> {
            List<Long> ids = new ArrayList<>();
            for (Incident i : incidents.findByStatusNot(IncidentStatus.CLOSED)) ids.add(i.getId());
            ids.sort(Long::compare);
            return AutomationRunner.run(rules(), ids, engine::snapshotOf, this::apply, this::record, limits, dry);
        });
    }

    private String apply(Rule rule, Action action, TicketSnapshot t) {
        String actor = "rule:" + rule.name();
        ActionType type = ActionType.byKey(action.type());
        String v = action.value() == null ? "" : action.value().trim();
        boolean finished = "Solved".equals(t.status()) || "Closed".equals(t.status());
        switch (type) {
            case SET_PRIORITY: {
                Integer sev = TicketVocabulary.severity(v);
                if (sev == null) throw new IllegalArgumentException("unknown priority " + v);
                if (sev == t.severity()) return "priority already " + v;
                engine.update(t.id(), new IncidentPatch(null, null, null, null, null, null, sev, null, null, null), actor);
                return "priority -> " + v + " (SLA target follows the new severity)";
            }
            case ADD_TAG:
                return engine.changeTag(t.id(), v, true, actor) ? "tag added: " + v : "tag " + v + " already present";
            case REMOVE_TAG:
                return engine.changeTag(t.id(), v, false, actor) ? "tag removed: " + v : "tag " + v + " not present";
            case SET_TEAM:
                if (v.equalsIgnoreCase(t.team())) return "team already " + v;
                engine.update(t.id(), new IncidentPatch(null, null, null, null, null, null, null, v, null, null), actor);
                return "team -> " + v;
            case SET_HOLD:
                engine.setHold(t.id(), v, actor);
                return "status -> " + ("NONE".equalsIgnoreCase(v) ? "Open" : "CUSTOMER".equalsIgnoreCase(v) ? "Pending" : "On-hold");
            case ESCALATE:
                if (finished) return "skipped: ticket is " + t.status();
                engine.escalate(t.id(), v.isEmpty() ? "Rule '" + rule.name() + "'" : v, actor, false);
                return "escalated";
            case CLOSE:
                engine.close(t.id(), actor);
                return "closed";
            case NOTIFY_ADMIN:
                notifier.toRole(Role.ADMIN, "RULE", v + " (" + t.code() + ")", t.id());
                return "admins notified";
            default:
                throw new IllegalStateException("unhandled action " + type);
        }
    }

    /** Per-ticket rule log (shows up in the ticket history) + fire counter on the rule. */
    private void record(Rule rule, TicketSnapshot t, List<String> results) {
        audit.history(t.id(), "RULE_FIRED", "Rule '" + rule.name() + "' fired: " + String.join("; ", results), "rule:" + rule.name());
        if (rule.id() == null) return;
        repo.findById(rule.id()).ifPresent(e -> {
            e.setFireCount(e.getFireCount() + 1);
            e.setLastFiredAt(Instant.now());
            repo.save(e);
        });
    }

    // ===== entity <-> rule =====================================================================

    private Rule toRule(RuleEntity e) {
        return new Rule(e.getId(), e.getName(), e.getKind(),
                e.getEvents() == null || e.getEvents().isBlank() ? List.of() : Arrays.asList(e.getEvents().split(",")),
                read(e.getAllJson(), CONDITIONS), read(e.getAnyJson(), CONDITIONS), read(e.getActionsJson(), ACTIONS), e.isActive(), e.getPosition());
    }

    private void fill(RuleEntity e, Rule r) {
        e.setName(r.name());
        e.setKind(r.kind());
        e.setEvents(String.join(",", r.events()));
        e.setAllJson(write(r.all()));
        e.setAnyJson(write(r.any()));
        e.setActionsJson(write(r.actions()));
        e.setActive(r.active());
    }

    private <T> List<T> read(String text, TypeReference<List<T>> type) {
        if (text == null || text.isBlank()) return List.of();
        try {
            return json.readValue(text, type);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("stored rule is unreadable: " + ex.getOriginalMessage());
        }
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("cannot store rule: " + ex.getOriginalMessage());
        }
    }
}
