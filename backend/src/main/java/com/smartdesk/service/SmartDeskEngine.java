package com.smartdesk.service;

import com.smartdesk.dsa.*;
import com.smartdesk.event.EventBus;
import com.smartdesk.event.EventType;
import com.smartdesk.event.TicketEvent;
import com.smartdesk.event.TicketSnapshot;
import com.smartdesk.model.*;
import com.smartdesk.repo.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * THE WRITE SIDE: runs the ticket lifecycle and owns the routing decisions.
 *
 *   created -> global HEAP -> strategy picks an engineer -> engineer's PRIORITY QUEUE -> in progress -> solved -> closed
 *   SLA breached -> escalation -> senior engineer
 *
 * What it does NOT do any more (see ARCHITECTURE.md):
 *   - notifications, live push, business rules   -> subscribers of the EventBus (it only publishes facts)
 *   - history / algorithm log                    -> AuditService
 *   - heap + queue bookkeeping                   -> DispatchQueues (pure Java)
 *   - SLA time arithmetic                        -> SlaClock (pure Java)
 *   - read models for the UI                     -> EngineQueries
 *
 * CONCURRENCY: every public method that touches the queues is synchronized on this object (single writer), and events
 * are published while the lock is held, so subscribers see changes in the order they happened. Subscribers may call
 * back into the engine (the lock is re-entrant); {@link #dispatch()} guards against being re-entered mid-pass.
 * The database is the source of truth; heap and queues are an index rebuilt at start-up by {@link #rebuild()}.
 */
@Service
public class SmartDeskEngine {
    private static final List<IncidentStatus> OPEN = List.of(IncidentStatus.UNASSIGNED, IncidentStatus.QUEUED, IncidentStatus.IN_PROGRESS);

    private final IncidentRepository incidents;
    private final EngineerRepository engineers;
    private final SlaRuleRepository slaRules;
    private final ServiceNodeRepository serviceNodes;
    private final ServiceDependencyRepository serviceDeps;
    private final AuditService audit;
    private final EventBus bus;
    private final DispatchQueues queues;
    private final SlaClock clock;
    private final ServiceGraph graph;

    private volatile boolean autoDispatch = true;   // false = "manual step mode": tickets wait in the heap until dispatchOne()
    private volatile RoutingStrategies.Strategy strategy = new RoutingStrategies.Smart();   // who receives the next ticket
    private final Set<Long> waitingLogged = new HashSet<>();   // tickets already reported as "waiting in the heap"
    private boolean dispatching;                                // re-entrancy guard for dispatch()
    private boolean dispatchAgain;

    public SmartDeskEngine(IncidentRepository incidents, EngineerRepository engineers, SlaRuleRepository slaRules,
                           ServiceNodeRepository serviceNodes, ServiceDependencyRepository serviceDeps, AuditService audit,
                           EventBus bus, DispatchQueues queues, SlaClock clock, ServiceGraph graph) {
        this.incidents = incidents;
        this.engineers = engineers;
        this.slaRules = slaRules;
        this.serviceNodes = serviceNodes;
        this.serviceDeps = serviceDeps;
        this.audit = audit;
        this.bus = bus;
        this.queues = queues;
        this.clock = clock;
        this.graph = graph;
    }

    public static String codeFor(long id) { return "INC-" + (1000 + id); }

    // ===== settings ============================================================================

    public double getTimeScale() { return clock.scale(); }
    public boolean isPaused() { return clock.paused(); }
    public boolean isAutoDispatch() { return autoDispatch; }
    public RoutingStrategies.Strategy getStrategy() { return strategy; }
    public ServiceGraph graph() { return graph; }

    /** Runs {@code work} while holding the engine lock: lets read models and rule runs see a consistent state. */
    public synchronized <T> T exclusive(Supplier<T> work) { return work.get(); }

    /** Switch the assignment strategy at runtime: ROUND_ROBIN, SPARE_CAPACITY or SMART. The heap order is unchanged. */
    public synchronized void setStrategy(String id) {
        this.strategy = RoutingStrategies.byId(id);
        audit.algo("GREEDY", "STRATEGY -> " + strategy.label(), strategy.description());
        settingsChanged();
    }

    /** Changing the speed keeps every open ticket's elapsed SLA time unchanged (createdAt is re-based). */
    public synchronized void setTimeScale(double s) {
        double ns = Math.max(1, s);
        if (ns != clock.scale()) {
            for (Incident i : incidents.findByStatusIn(OPEN)) {
                i.setCreatedAt(clock.rebase(i.getCreatedAt(), ns));       // measures with the OLD scale, so call before setScale
                incidents.save(i);
            }
            clock.setScale(ns);
        }
        settingsChanged();
    }

    /** Freeze / resume the SLA clock. On resume every open ticket is shifted forward by the time it was frozen. */
    public synchronized void setPaused(boolean p) {
        if (p == clock.paused()) return;
        if (p) {
            clock.pause();
        } else {
            long now = clock.nowMs();
            for (Incident i : incidents.findByStatusIn(OPEN)) {
                Instant shifted = clock.shiftAfterPause(i.getCreatedAt(), now);
                if (!shifted.equals(i.getCreatedAt())) { i.setCreatedAt(shifted); incidents.save(i); }
            }
            clock.resume();
        }
        settingsChanged();
    }

    /** Manual step mode: new tickets stay in the global heap until someone calls dispatchOne(). */
    public synchronized void setAutoDispatch(boolean v) {
        this.autoDispatch = v;
        if (v) dispatch();
        settingsChanged();
    }

    private void settingsChanged() { bus.publish(TicketEvent.system(EventType.SETTINGS_CHANGED)); }

    // ===== start-up ============================================================================

    public synchronized void rebuild() {
        queues.clear();
        waitingLogged.clear();
        loadGraph();
        for (Engineer e : engineers.findAll()) queues.lane(e.getId());
        for (Incident inc : incidents.findByStatusIn(OPEN)) {
            HeapItem it = new HeapItem(inc.getId(), inc.getCode(), inc.getPriorityScore(), inc.getId());
            if (inc.getAssignedEngineerId() == null || inc.getStatus() == IncidentStatus.UNASSIGNED) {
                inc.setStatus(IncidentStatus.UNASSIGNED);
                queues.global().insert(it);
            } else if (inc.getStatus() == IncidentStatus.QUEUED) {
                queues.lane(inc.getAssignedEngineerId()).queue().insert(it);
            } else {
                queues.lane(inc.getAssignedEngineerId()).inProgress(inc.getId());
            }
        }
        for (Engineer e : engineers.findAll()) promote(e, queues.lane(e.getId()));
        dispatch();
    }

    public synchronized void loadGraph() {
        graph.clear();
        serviceNodes.findAll().forEach(s -> graph.addService(s.getName()));
        serviceDeps.findAll().forEach(d -> graph.addDependency(d.getUpstream(), d.getDependent()));
    }

    // ===== 1. creation: heap insert + dispatch =================================================

    public synchronized Incident submit(Incident inc, String actor) {
        if (inc.getSlaTargetMin() <= 0) inc.setSlaTargetMin(slaTarget(inc.getSeverity()));
        inc.setStatus(IncidentStatus.UNASSIGNED);
        inc.setCreatedAt(Instant.now());
        inc.setPriorityScore(score(inc));
        inc = incidents.save(inc);
        inc.setCode(codeFor(inc.getId()));
        inc = incidents.save(inc);

        audit.history(inc.getId(), "CREATED", "Incident created from " + inc.getSource() + " by " + actor, actor);
        audit.history(inc.getId(), "PREDICTED", "Prediction engine: category=" + inc.getCategory() + ", service=" + inc.getService()
                + ", application=" + inc.getApplication() + ", location=" + inc.getLocation() + ", severity=Sev-" + inc.getSeverity()
                + ", SLA=" + inc.getSlaTargetMin() + " min, team=" + inc.getTeam(), "system");

        queues.global().insert(new HeapItem(inc.getId(), inc.getCode(), inc.getPriorityScore(), inc.getId()));
        audit.algo("HEAP", "INSERT " + inc.getCode(), String.format("score=%.1f, heapSize=%d, comparisons=%d, swaps=%d",
                inc.getPriorityScore(), queues.global().size(), queues.global().comparisons, queues.global().swaps));
        audit.history(inc.getId(), "HEAP_INSERT", String.format("Inserted into the global priority heap with score %.1f (impact on %d downstream services)",
                inc.getPriorityScore(), graph.impactCount(inc.getService())), "system");

        // Published BEFORE dispatch: customer notification and triggers see the ticket as New, exactly as a Zendesk trigger would.
        bus.publish(TicketEvent.of(EventType.TICKET_CREATED, snapshot(inc)));

        dispatch();
        return incidents.findById(inc.getId()).orElse(inc);
    }

    /**
     * Drain the global heap: highest priority first, each ticket goes to the engineer the strategy picks.
     * A ticket nobody can take right now (e.g. an escalated ticket while every senior is busy) is parked for this
     * round so it does not block lower-priority tickets, then put back with its score intact.
     * Re-entrant calls (a rule reacting to an event published inside a pass) only ask for one more pass.
     */
    private void dispatch() {
        if (!autoDispatch) return;
        if (dispatching) { dispatchAgain = true; return; }
        dispatching = true;
        try {
            do {
                dispatchAgain = false;
                dispatchPass();
            } while (dispatchAgain);
        } finally {
            dispatching = false;
        }
    }

    private void dispatchPass() {
        List<HeapItem> held = new ArrayList<>();
        int guard = 0;
        PriorityHeap global = queues.global();
        while (!global.isEmpty() && guard++ < 500) {
            HeapItem top = global.peek();
            Incident inc = incidents.findById(top.id).orElse(null);
            if (inc == null || inc.getStatus() != IncidentStatus.UNASSIGNED) {
                global.extractMax();
                continue;
            }
            GreedyAssigner.Decision d = strategy.choose(inc.getTeam(), inc.getSeverity(), inc.getEscalationLevel(), engineerViews());
            if (d.chosen() == null) {
                global.extractMax();
                held.add(top);
                if (waitingLogged.add(inc.getId())) {
                    if (inc.getEscalationLevel() > 0) {
                        audit.algo("GREEDY", "ESCALATION WAITING " + inc.getCode(), "no senior engineer has free capacity; the ticket keeps the top priority and is assigned as soon as a senior frees up");
                        audit.history(inc.getId(), "WAITING_FOR_SENIOR", "Escalated ticket is waiting in the global heap for a senior engineer", "system");
                        bus.publish(TicketEvent.of(EventType.ESCALATION_WAITING, snapshot(inc),
                                Map.of("message", "Escalated " + inc.getCode() + " is waiting for a senior engineer (all seniors are busy or away)")));
                    } else {
                        audit.algo("GREEDY", "NO ENGINEER for " + inc.getCode(), "every engineer is unavailable, full or reserved for escalations; the ticket waits in the global heap");
                    }
                }
                continue;
            }
            global.extractMax();
            audit.algo("HEAP", "EXTRACT-MAX " + inc.getCode(), String.format("score=%.1f, heapSize=%d, comparisons=%d, swaps=%d",
                    top.score, global.size(), global.comparisons, global.swaps));
            assign(inc, d);
        }
        for (HeapItem h : held) global.insert(h);
    }

    private void assign(Incident inc, GreedyAssigner.Decision d) {
        GreedyAssigner.Candidate c = d.chosen();
        waitingLogged.remove(inc.getId());
        Engineer e = engineers.findById(c.id()).orElseThrow();
        strategy.onAssigned(e.getId());
        DispatchQueues.Lane lane = queues.lane(e.getId());

        inc.setAssignedEngineerId(e.getId());
        inc.setAssignedEngineerName(e.getName());
        inc.setStatus(IncidentStatus.QUEUED);
        inc = incidents.save(inc);

        lane.queue().insert(new HeapItem(inc.getId(), inc.getCode(), inc.getPriorityScore(), inc.getId()));
        String qStats = String.format("%s's queue size=%d, comparisons=%d, swaps=%d", e.getName(), lane.queue().size(), lane.queue().comparisons, lane.queue().swaps);

        audit.algo("GREEDY", "ASSIGN " + inc.getCode() + " -> " + e.getName(), tableText(d));
        audit.algo("PRIORITY_QUEUE", "INSERT " + inc.getCode(), qStats);
        audit.history(inc.getId(), "ASSIGNED", String.format("Greedy selected %s (total %.1f = skill %.0f + workload %.1f + capacity %.1f + experience %.1f%s)",
                e.getName(), c.total(), c.skill(), c.workload(), c.capacity(), c.experience(), c.seniorBonus() > 0 ? " + senior bonus 30" : ""), "system");

        bus.publish(TicketEvent.of(EventType.TICKET_ASSIGNED, snapshot(inc), Map.of("load", lane.load(), "capacity", e.getMaxCapacity())));
        promote(e, lane);
    }

    /** If the engineer is idle, move Queue[0] -> In Progress. */
    private void promote(Engineer e, DispatchQueues.Lane lane) {
        while (lane.inProgress() == null && !lane.queue().isEmpty()) {
            HeapItem it = lane.queue().extractMax();
            Incident inc = incidents.findById(it.id).orElse(null);
            if (inc == null || inc.getStatus() != IncidentStatus.QUEUED) continue;
            inc.setStatus(IncidentStatus.IN_PROGRESS);
            inc.setStartedAt(Instant.now());
            inc = incidents.save(inc);
            lane.inProgress(inc.getId());
            audit.algo("PRIORITY_QUEUE", "EXTRACT-MAX " + inc.getCode(), e.getName() + " starts " + inc.getCode() + "; remaining queue: " + labels(lane.queue()));
            audit.history(inc.getId(), "STARTED", e.getName() + " started working on the ticket", e.getName());
            bus.publish(TicketEvent.of(EventType.TICKET_STARTED, snapshot(inc)));
        }
    }

    // ===== 2. solve / close ====================================================================

    /** In Progress -> Solved -> Queue[0] -> In Progress, then re-run dispatch (a slot was freed). */
    public synchronized Incident resolve(Long id, String actor) {
        Incident inc = incidents.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown incident"));
        if (inc.getStatus() != IncidentStatus.IN_PROGRESS) throw new IllegalStateException("Only an IN_PROGRESS ticket can be resolved");
        Long engId = inc.getAssignedEngineerId();
        inc.setStatus(IncidentStatus.RESOLVED);
        inc.setResolvedAt(Instant.now());
        inc.setResolutionMin(elapsedMin(inc));
        inc = incidents.save(inc);

        DispatchQueues.Lane lane = queues.lane(engId);
        if (id.equals(lane.inProgress())) lane.inProgress(null);
        audit.history(id, "RESOLVED", String.format("Resolved by %s after %.0f min (SLA %d min)", actor, inc.getResolutionMin(), inc.getSlaTargetMin()), actor);
        audit.algo("WORKFLOW", "RESOLVE " + inc.getCode(), "In Progress -> Completed -> Queue[0] -> In Progress");
        bus.publish(TicketEvent.of(EventType.TICKET_SOLVED, snapshot(inc)));

        engineers.findById(engId).ifPresent(e -> promote(e, lane));
        dispatch();
        return incidents.findById(id).orElse(inc);
    }

    public synchronized Incident close(Long id, String actor) {
        Incident inc = incidents.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown incident"));
        if (inc.getStatus() != IncidentStatus.RESOLVED) throw new IllegalStateException("Only a RESOLVED ticket can be closed");
        inc.setStatus(IncidentStatus.CLOSED);
        inc.setClosedAt(Instant.now());
        inc = incidents.save(inc);
        audit.history(id, "CLOSED", "Ticket closed by " + actor, actor);
        bus.publish(TicketEvent.of(EventType.TICKET_CLOSED, snapshot(inc)));
        return incidents.findById(id).orElse(inc);
    }

    // ===== 3. escalation =======================================================================

    public synchronized Incident escalate(Long id, String reason, String actor, boolean auto) {
        Incident inc = incidents.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown incident"));
        if (inc.getStatus() == IncidentStatus.RESOLVED || inc.getStatus() == IncidentStatus.CLOSED) return inc;

        inc.setEscalationLevel(inc.getEscalationLevel() + 1);              // 1. increase priority
        if (auto) inc.setSlaBreached(true);                                // 2. mark SLA breached
        double old = inc.getPriorityScore();
        inc.setPriorityScore(score(inc));
        inc = incidents.save(inc);

        String msg = (auto ? "SLA BREACHED - automatic escalation. " : "Manual escalation. ") + reason
                + String.format(" Priority %.0f -> %.0f (level %d)", old, inc.getPriorityScore(), inc.getEscalationLevel());
        audit.history(id, "ESCALATED", msg, actor);                        // 3. escalation log
        audit.algo("ESCALATION", "ESCALATE " + inc.getCode(), msg);
        bus.publish(TicketEvent.of(EventType.TICKET_ESCALATED, snapshot(inc), Map.of("auto", auto, "reason", reason == null ? "" : reason)));  // 4. notify admins + owner

        inc = incidents.findById(id).orElse(inc);                          // triggers may have changed the ticket meanwhile
        if (inc.getStatus() == IncidentStatus.RESOLVED || inc.getStatus() == IncidentStatus.CLOSED) return inc;

        // 5. reassign to a senior engineer if the current owner is not senior
        if (inc.getStatus() == IncidentStatus.UNASSIGNED) {
            queues.global().update(id, inc.getPriorityScore());
            dispatch();
        } else {
            Engineer cur = inc.getAssignedEngineerId() == null ? null : engineers.findById(inc.getAssignedEngineerId()).orElse(null);
            boolean seniorFree = engineerViews().stream().anyMatch(v -> v.senior() && v.available() && v.load() < v.capacity());
            DispatchQueues.Lane lane = cur == null ? null : queues.lane(cur.getId());
            if (cur != null && !cur.isSenior() && !seniorFree && id.equals(lane.inProgress())) {
                // work has already started and no senior can take over: do not stop it, keep the raised priority
                audit.history(id, "ESCALATION_HELD", cur.getName() + " keeps the ticket: no senior engineer has free capacity right now", "system");
                audit.algo("ESCALATION", "NO SENIOR FREE " + inc.getCode(), cur.getName() + " keeps the in-progress ticket; no senior has free capacity");
                bus.publish(TicketEvent.of(EventType.ESCALATION_WAITING, snapshot(inc),
                        Map.of("message", "Escalated " + inc.getCode() + " stays with " + cur.getName() + " - no senior engineer has free capacity")));
                reposition(inc);
            } else if (cur != null && !cur.isSenior()) {
                if (id.equals(lane.inProgress())) lane.inProgress(null); else lane.queue().remove(id);
                inc.setStatus(IncidentStatus.UNASSIGNED);
                inc.setAssignedEngineerId(null);
                inc.setAssignedEngineerName(null);
                inc = incidents.save(inc);
                queues.global().insert(new HeapItem(id, inc.getCode(), inc.getPriorityScore(), id));
                audit.history(id, "REASSIGN", "Removed from " + cur.getName() + " and returned to the global heap for a senior engineer", "system");
                bus.publish(TicketEvent.of(EventType.TICKET_REQUEUED, snapshot(inc)));
                promote(cur, lane);
                dispatch();
            } else {
                reposition(inc);
            }
        }
        return incidents.findById(id).orElse(inc);
    }

    // ===== 4. editing ==========================================================================

    public synchronized Incident update(Long id, IncidentPatch p, String actor) {
        Incident inc = incidents.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown incident"));
        List<String> changed = new ArrayList<>();
        if (p.title() != null && !p.title().isBlank()) { inc.setTitle(p.title()); changed.add("title"); }
        if (p.description() != null) { inc.setDescription(p.description()); changed.add("description"); }
        if (p.category() != null && !p.category().isBlank()) { inc.setCategory(p.category()); changed.add("category"); }
        if (p.service() != null && !p.service().isBlank()) { inc.setService(p.service()); changed.add("service"); }
        if (p.application() != null && !p.application().isBlank()) { inc.setApplication(p.application()); changed.add("application"); }
        if (p.location() != null && !p.location().isBlank()) { inc.setLocation(p.location()); changed.add("location"); }
        if (p.team() != null && !p.team().isBlank()) { inc.setTeam(p.team()); changed.add("team"); }
        if (p.estMinutes() != null && p.estMinutes() > 0) { inc.setEstMinutes(p.estMinutes()); changed.add("estimate"); }
        if (p.severity() != null && p.severity() >= 1 && p.severity() <= 4 && p.severity() != inc.getSeverity()) {
            inc.setSeverity(p.severity());
            inc.setSlaTargetMin(slaTarget(p.severity()));
            changed.add("severity->Sev-" + p.severity());
        }
        if (p.slaTargetMin() != null && p.slaTargetMin() > 0) { inc.setSlaTargetMin(p.slaTargetMin()); changed.add("SLA"); }
        inc.setPriorityScore(score(inc));
        inc = incidents.save(inc);
        reposition(inc);
        audit.history(id, "UPDATED", "Updated " + String.join(", ", changed) + String.format(" (priority now %.0f)", inc.getPriorityScore()), actor);
        audit.algo("PRIORITY_QUEUE", "RE-PRIORITISE " + inc.getCode(), "changed: " + changed + String.format(", new score %.1f", inc.getPriorityScore()));
        bus.publish(TicketEvent.of(EventType.TICKET_UPDATED, snapshot(inc)));
        return incidents.findById(id).orElse(inc);
    }

    /** Adds or removes one tag. Returns false (and publishes nothing) if the ticket already was in that state. */
    public synchronized boolean changeTag(Long id, String tag, boolean add, String actor) {
        Incident inc = incidents.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown incident"));
        Set<String> tags = TicketVocabulary.tags(inc.getTags());
        String t = tag.trim().toLowerCase();
        if (add ? !tags.add(t) : !tags.remove(t)) return false;
        inc.setTags(TicketVocabulary.joinTags(tags));
        inc = incidents.save(inc);
        audit.history(id, "UPDATED", (add ? "Tag added: " : "Tag removed: ") + t, actor);
        bus.publish(TicketEvent.of(EventType.TICKET_UPDATED, snapshot(inc)));
        return true;
    }

    /** Pending (waiting for the requester) / On-hold (waiting for a third party) / none. Only for tickets that are not solved. */
    public synchronized Incident setHold(Long id, String reason, String actor) {
        Incident inc = incidents.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown incident"));
        if (!OPEN.contains(inc.getStatus())) throw new IllegalStateException("Only unsolved tickets can be set to Pending or On-hold");
        String r = reason == null || reason.isBlank() || reason.equalsIgnoreCase("NONE") ? null : reason.toUpperCase();
        if (r != null && !r.equals("CUSTOMER") && !r.equals("THIRD_PARTY")) throw new IllegalArgumentException("reason must be CUSTOMER, THIRD_PARTY or NONE");
        if (Objects.equals(r, inc.getHoldReason())) return inc;
        inc.setHoldReason(r);
        inc = incidents.save(inc);
        audit.history(id, "UPDATED", "Status set to " + TicketVocabulary.status(inc) + (r == null ? "" : " (SLA clock keeps running)"), actor);
        bus.publish(TicketEvent.of(EventType.TICKET_UPDATED, snapshot(inc)));
        return inc;
    }

    private void reposition(Incident inc) {
        queues.reposition(inc.getId(), inc.getAssignedEngineerId(), inc.getPriorityScore());
    }

    // ===== 5. SLA clock ========================================================================

    /** Called every few seconds: SLA state machine + re-scoring + heap/queue reorder. */
    public synchronized void tick() {
        List<Long> breached = new ArrayList<>();
        for (Incident inc : incidents.findByStatusIn(OPEN)) {
            double el = elapsedMin(inc);
            SlaEngine.State s = SlaEngine.state(inc.getSlaTargetMin(), el);
            if (s == SlaEngine.State.BREACHED && !inc.isSlaBreached()) {
                breached.add(inc.getId());
            } else if (s == SlaEngine.State.WARNING && !inc.isSlaWarned()) {
                inc.setSlaWarned(true);
                inc = incidents.save(inc);
                String m = String.format("SLA warning on %s: %.0f min remaining", inc.getCode(), SlaEngine.remaining(inc.getSlaTargetMin(), el));
                audit.history(inc.getId(), "SLA_WARNING", m, "system");
                bus.publish(TicketEvent.of(EventType.SLA_WARNING, snapshot(inc), Map.of("message", m)));
            }
        }
        for (Long id : breached) {
            Incident inc = incidents.findById(id).orElse(null);
            if (inc == null) continue;
            double rem = SlaEngine.remaining(inc.getSlaTargetMin(), elapsedMin(inc));
            escalate(id, String.format("Remaining = target %d - elapsed = %.0f min <= 0.", inc.getSlaTargetMin(), rem), "system", true);
        }

        // priority = f(SLA burn): re-score everything and restore heap order in O(n)
        for (Incident inc : incidents.findByStatusIn(OPEN)) {
            double ns = score(inc);
            if (Math.abs(ns - inc.getPriorityScore()) > 0.5) {
                inc.setPriorityScore(ns);
                incidents.save(inc);
            }
            HeapItem it = queues.find(inc.getId(), inc.getAssignedEngineerId());
            if (it != null) it.score = inc.getPriorityScore();
        }
        queues.rebuildAll();
        bus.publish(new TicketEvent(EventType.CLOCK_TICK, 0L, null,
                Map.of("t", System.currentTimeMillis(), "heap", queues.global().size(), "paused", clock.paused(), "scale", clock.scale())));
    }

    // ===== 6. routing what-if, manual step, demo =============================================

    /** What-if: who would the current strategy pick for this kind of ticket right now? Nothing is committed. */
    public synchronized GreedyAssigner.Decision simulate(String team, int severity, int escalationLevel) {
        return strategy.choose(team, severity, escalationLevel, engineerViews());
    }

    /** An engineer became available / changed capacity: let waiting tickets in the global heap flow out. */
    public synchronized void redispatch() {
        for (Engineer e : engineers.findAll()) queues.lane(e.getId());
        dispatch();
        bus.publish(TicketEvent.system(EventType.REDISPATCHED));
    }

    /**
     * MANUAL STEP: take the top of the global heap (extract-max), run the routing choice and put it in the
     * chosen engineer's priority queue - exactly one ticket, so it can be explained step by step.
     */
    public synchronized Map<String, Object> dispatchOne() {
        PriorityHeap global = queues.global();
        while (!global.isEmpty()) {
            HeapItem top = global.peek();
            Incident inc = incidents.findById(top.id).orElse(null);
            if (inc == null || inc.getStatus() != IncidentStatus.UNASSIGNED) { global.extractMax(); continue; }
            GreedyAssigner.Decision d = strategy.choose(inc.getTeam(), inc.getSeverity(), inc.getEscalationLevel(), engineerViews());
            if (d.chosen() == null) throw new IllegalStateException("No eligible engineer: everyone is away or at full capacity");
            global.extractMax();
            audit.algo("HEAP", "EXTRACT-MAX " + inc.getCode(), String.format("score=%.1f, heapSize=%d, comparisons=%d, swaps=%d",
                    top.score, global.size(), global.comparisons, global.swaps));
            assign(inc, d);
            bus.publish(TicketEvent.of(EventType.TICKET_DISPATCHED, snapshot(incidents.findById(inc.getId()).orElse(inc))));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", inc.getCode());
            m.put("engineer", d.chosen().name());
            return m;
        }
        throw new IllegalStateException("The global heap is empty - nothing to dispatch");
    }

    /** DEMO: fast-forward one ticket's SLA clock to just past its target so the escalation engine fires right now. */
    public synchronized Incident forceBreach(Long id, String actor) {
        Incident inc = incidents.findById(id).orElseThrow(() -> new IllegalArgumentException("Unknown incident"));
        if (!OPEN.contains(inc.getStatus())) throw new IllegalStateException("Only open tickets can be fast-forwarded");
        if (inc.isSlaBreached()) throw new IllegalStateException("The SLA of this ticket is already breached");
        inc.setCreatedAt(clock.createdAtForElapsed(inc.getSlaTargetMin() + 1));
        incidents.save(inc);
        audit.history(id, "SLA_FORCED", "Demo: the SLA clock of this ticket was fast-forwarded past its " + inc.getSlaTargetMin() + " min target", actor);
        tick();
        return incidents.findById(id).orElse(inc);
    }

    // ===== helpers =============================================================================

    public double elapsedMin(Incident inc) { return clock.elapsedMin(inc.getCreatedAt(), inc.getResolvedAt()); }

    public double score(Incident inc) {
        return PriorityScorer.score(inc.getSeverity(), inc.getSlaTargetMin(), elapsedMin(inc), graph.impactCount(inc.getService()), inc.getEscalationLevel());
    }

    public int slaTarget(int severity) {
        return slaRules.findBySeverity(severity).map(SlaRule::getTargetMinutes).orElse(SlaEngine.targetMinutes(severity));
    }

    /** Immutable copy of a ticket for events and rules. ageMin / solvedAgeMin are virtual minutes (see SlaClock). */
    public TicketSnapshot snapshot(Incident i) {
        return new TicketSnapshot(i.getId(), i.getCode(), i.getTitle(), TicketVocabulary.status(i), TicketVocabulary.priority(i.getSeverity()),
                i.getSeverity(), i.getTicketType(), i.getTeam(), i.getService(), i.getSource(), TicketVocabulary.tags(i.getTags()),
                i.getCustomerId(), i.getAssignedEngineerId(), i.getAssignedEngineerName(), i.getEscalationLevel(), i.isSlaBreached(),
                clock.minutesSince(i.getCreatedAt()), i.getResolvedAt() == null ? -1 : clock.minutesSince(i.getResolvedAt()));
    }

    /** Current state of a ticket straight from the database; null if it does not exist. Used by the rules engine. */
    public TicketSnapshot snapshotOf(long id) {
        return incidents.findById(id).map(this::snapshot).orElse(null);
    }

    private List<GreedyAssigner.EngineerView> engineerViews() {
        List<GreedyAssigner.EngineerView> out = new ArrayList<>();
        for (Engineer e : engineers.findAll()) {
            out.add(new GreedyAssigner.EngineerView(e.getId(), e.getName(), skillSet(e), e.getExperienceYears(),
                    e.getMaxCapacity(), queues.load(e.getId()), e.isAvailable(), e.isSenior()));
        }
        return out;
    }

    public static Set<String> skillSet(Engineer e) {
        Set<String> s = new LinkedHashSet<>();
        if (e.getSkills() != null) for (String x : e.getSkills().split(",")) if (!x.isBlank()) s.add(x.trim());
        return s;
    }

    private static String labels(PriorityHeap q) {
        StringBuilder sb = new StringBuilder("[");
        for (HeapItem i : q.sortedView()) sb.append(i.label).append(' ');
        return sb.toString().trim() + "]";
    }

    private static String tableText(GreedyAssigner.Decision d) {
        StringBuilder sb = new StringBuilder();
        for (GreedyAssigner.Candidate c : d.table())
            sb.append(c.name()).append('=').append(c.eligible() ? String.valueOf(c.total()) : "x(" + c.reason() + ")").append(" | ");
        return sb.toString();
    }
}
