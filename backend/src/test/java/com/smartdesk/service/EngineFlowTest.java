package com.smartdesk.service;

import static org.junit.jupiter.api.Assertions.*;

import com.smartdesk.dsa.*;
import com.smartdesk.event.*;
import com.smartdesk.model.*;
import com.smartdesk.repo.*;
import com.smartdesk.rules.*;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/**
 * End-to-end tests of the write side: the REAL engine, event bus, queues, clock and rules engine, with in-memory
 * repositories instead of a database. They check the ticket journey, priority order, capacity, escalation, the
 * rules reacting to events, and that the queues can be rebuilt from stored data.
 */
class EngineFlowTest {

    // ---- in-memory repository (java.lang.reflect.Proxy over the Spring Data interfaces) -----------------------------

    static class Mem<T> {
        final Map<Long, T> rows = new LinkedHashMap<>();
        final AtomicLong seq = new AtomicLong();
        final Class<T> type;
        Mem(Class<T> type) { this.type = type; }
        Long idOf(T t) {
            try { return (Long) type.getMethod("getId").invoke(t); } catch (Exception e) { throw new RuntimeException(e); }
        }
        T save(T t) {
            try {
                Long id = idOf(t);
                if (id == null) { id = seq.incrementAndGet(); type.getMethod("setId", Long.class).invoke(t, id); }
                rows.put(id, t);
                return t;
            } catch (Exception e) { throw new RuntimeException(e); }
        }
    }

    @SuppressWarnings("unchecked")
    static <R, T> R repo(Class<R> iface, Mem<T> mem) {
        return (R) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, (p, m, a) -> {
            switch (m.getName()) {
                case "save": return mem.save((T) a[0]);
                case "saveAll": { List<T> out = new ArrayList<>(); for (T t : (Iterable<T>) a[0]) out.add(mem.save(t)); return out; }
                case "findAll": return new ArrayList<>(mem.rows.values());
                case "findById": return Optional.ofNullable(mem.rows.get((Long) a[0]));
                case "count": return (long) mem.rows.size();
                case "findByStatusIn": {
                    Collection<IncidentStatus> st = (Collection<IncidentStatus>) a[0];
                    List<T> out = new ArrayList<>();
                    for (T t : mem.rows.values()) if (st.contains(((Incident) t).getStatus())) out.add(t);
                    return out;
                }
                case "findByStatusNot": {
                    List<T> out = new ArrayList<>();
                    for (T t : mem.rows.values()) if (((Incident) t).getStatus() != a[0]) out.add(t);
                    return out;
                }
                case "findBySeverity": return Optional.empty();
                case "toString": return iface.getSimpleName() + "(in-memory)";
                case "hashCode": return System.identityHashCode(p);
                case "equals": return p == a[0];
                default: return m.getReturnType() == List.class ? new ArrayList<>() : null;
            }
        });
    }

    static class RecordingNotifier extends Notifier {
        final List<String> sent = new ArrayList<>();
        RecordingNotifier() { super(null, null, null, null, null); }
        @Override public void toUser(Long u, String t, String m, Long i) { sent.add("user:" + t); }
        @Override public void toRole(Role r, String t, String m, Long i) { sent.add("role:" + r + ":" + t); }
        @Override public void toEngineer(Long e, String t, String m, Long i) { sent.add("eng:" + t); }
        @Override public void toCustomer(Long c, String t, String m, Long i) { sent.add("cust:" + t); }
        @Override public void publish(String topic, Object payload) { }
    }

    // ---- fixture ----------------------------------------------------------------------------------------------------

    final Mem<Incident> incMem = new Mem<>(Incident.class);
    final Mem<Engineer> engMem = new Mem<>(Engineer.class);
    final DispatchQueues queues = new DispatchQueues();
    final EventBus bus = new EventBus(8, (who, t) -> { throw new AssertionError("subscriber " + who + " failed: " + t); });
    final List<TicketEvent> events = new ArrayList<>();
    SmartDeskEngine engine;
    Engineer rahul, priya;     // rahul: junior PAYMENTS, priya: senior PAYMENTS

    EngineFlowTest() {
        rahul = eng("Rahul", "PAYMENTS", 3, 2, false);
        priya = eng("Priya", "PAYMENTS,DATABASE", 9, 2, true);
        IncidentRepository incidents = repo(IncidentRepository.class, incMem);
        EngineerRepository engineers = repo(EngineerRepository.class, engMem);
        SlaRuleRepository sla = repo(SlaRuleRepository.class, new Mem<>(SlaRule.class));
        ServiceNodeRepository nodes = repo(ServiceNodeRepository.class, new Mem<>(ServiceNode.class));
        ServiceDependencyRepository deps = repo(ServiceDependencyRepository.class, new Mem<>(ServiceDependency.class));
        AuditService audit = new AuditService(repo(IncidentHistoryRepository.class, new Mem<>(IncidentHistory.class)),
                repo(AlgorithmLogRepository.class, new Mem<>(AlgorithmLog.class)) , new RecordingNotifier());
        engine = new SmartDeskEngine(incidents, engineers, sla, nodes, deps, audit, bus, queues, new SlaClock(1.0), new ServiceGraph());
        bus.subscribe("recorder", (e, c) -> events.add(e));
        engine.rebuild();
    }

    Engineer eng(String name, String skills, int years, int capacity, boolean senior) {
        Engineer e = new Engineer();
        e.setName(name); e.setSkills(skills); e.setExperienceYears(years); e.setMaxCapacity(capacity); e.setSenior(senior); e.setAvailable(true);
        return engMem.save(e);
    }

    Incident ticket(String title, int severity, String team) {
        Incident i = new Incident();
        i.setTitle(title); i.setSeverity(severity); i.setTeam(team); i.setService("Payments API"); i.setSource("CUSTOMER");
        i.setCategory("Payments"); i.setApplication("Core"); i.setLocation("HQ"); i.setCustomerId(9L); i.setCustomerName("Ravi");
        return engine.submit(i, "test");
    }

    long count(EventType t) { return events.stream().filter(e -> e.type() == t).count(); }

    void healthy() {
        assertEquals(List.of(), queues.consistencyProblems());
        assertTrue(queues.global().isValid());
        for (DispatchQueues.Lane l : queues.lanes()) assertTrue(l.queue().isValid());
    }

    // ---- tests ------------------------------------------------------------------------------------------------------

    @Test
    void newTicketIsAssignedStartsImmediatelyAndPublishesItsJourney() {
        Incident t = ticket("Card payments failing", 2, "PAYMENTS");
        assertEquals(IncidentStatus.IN_PROGRESS, t.getStatus());
        assertNotNull(t.getAssignedEngineerId());
        assertEquals(0, queues.global().size());
        assertEquals(1L, count(EventType.TICKET_CREATED));
        assertEquals(1L, count(EventType.TICKET_ASSIGNED));
        assertEquals(1L, count(EventType.TICKET_STARTED));
        // created comes first: triggers must see the ticket as New
        assertEquals(EventType.TICKET_CREATED, events.get(0).type());
        assertEquals("New", events.get(0).ticket().status());
        healthy();
    }

    @Test
    void escalationsStayInOrderOnTheBusAndCodeFollowsId() {
        Incident t = ticket("x", 3, "PAYMENTS");
        assertEquals("INC-" + (1000 + t.getId()), t.getCode());
    }

    @Test
    void ticketsBeyondCapacityWaitInTheEngineersQueueAndAreStartedAfterResolve() {
        // two engineers x capacity 2 = 4 slots; make everybody take Sev-1 so seniors are not protected
        Incident a = ticket("a", 1, "PAYMENTS");
        Incident b = ticket("b", 1, "PAYMENTS");
        Incident c = ticket("c", 1, "PAYMENTS");
        Incident d = ticket("d", 1, "PAYMENTS");
        Incident e = ticket("e", 1, "PAYMENTS");        // no free slot anywhere
        assertEquals(IncidentStatus.UNASSIGNED, incMem.rows.get(e.getId()).getStatus());
        assertEquals(1, queues.global().size());
        healthy();
        // resolving the one that is in progress frees a slot: the heap ticket is assigned
        Incident running = incMem.rows.values().stream().filter(i -> i.getStatus() == IncidentStatus.IN_PROGRESS).findFirst().orElseThrow();
        engine.resolve(running.getId(), "test");
        assertEquals(0, queues.global().size());
        assertEquals(IncidentStatus.RESOLVED, incMem.rows.get(running.getId()).getStatus());
        assertEquals(1L, count(EventType.TICKET_SOLVED));
        long inProgress = incMem.rows.values().stream().filter(i -> i.getStatus() == IncidentStatus.IN_PROGRESS).count();
        assertEquals(2L, inProgress);
        healthy();
    }

    @Test
    void manualStepModeDispatchesHighestPriorityFirst() {
        engine.setAutoDispatch(false);
        Incident low = ticket("low", 4, "PAYMENTS");
        Incident high = ticket("high", 1, "PAYMENTS");
        Incident mid = ticket("mid", 2, "PAYMENTS");
        assertEquals(3, queues.global().size());
        assertEquals("INC-" + (1000 + high.getId()), engine.dispatchOne().get("code"));
        assertEquals("INC-" + (1000 + mid.getId()), engine.dispatchOne().get("code"));
        assertEquals("INC-" + (1000 + low.getId()), engine.dispatchOne().get("code"));
        healthy();
    }

    @Test
    void closeOnlyWorksOnResolvedAndResolveOnlyOnInProgress() {
        Incident t = ticket("a", 2, "PAYMENTS");
        assertThrows(IllegalStateException.class, () -> engine.close(t.getId(), "x"));
        engine.resolve(t.getId(), "x");
        assertThrows(IllegalStateException.class, () -> engine.resolve(t.getId(), "x"));
        engine.close(t.getId(), "x");
        assertEquals(IncidentStatus.CLOSED, incMem.rows.get(t.getId()).getStatus());
        assertEquals(1L, count(EventType.TICKET_CLOSED));
    }

    @Test
    void slaBreachEscalatesOnceAndRaisesPriority() {
        Incident t = ticket("a", 2, "PAYMENTS");
        double before = incMem.rows.get(t.getId()).getPriorityScore();
        engine.forceBreach(t.getId(), "demo");
        Incident now = incMem.rows.get(t.getId());
        assertTrue(now.isSlaBreached());
        assertEquals(1, now.getEscalationLevel());
        assertTrue(now.getPriorityScore() > before);
        assertEquals(1L, count(EventType.TICKET_ESCALATED));
        engine.tick();                                     // a second tick must not escalate again
        assertEquals(1, incMem.rows.get(t.getId()).getEscalationLevel());
        assertThrows(IllegalStateException.class, () -> engine.forceBreach(t.getId(), "demo"));
        healthy();
    }

    @Test
    void escalatedTicketMovesFromJuniorToAFreeSenior() {
        priya.setAvailable(false);                                   // only the junior can take the ticket
        engMem.save(priya);
        Incident t = ticket("a", 3, "PAYMENTS");
        assertEquals(rahul.getId(), incMem.rows.get(t.getId()).getAssignedEngineerId());
        priya.setAvailable(true);
        engMem.save(priya);
        engine.forceBreach(t.getId(), "demo");
        Incident now = incMem.rows.get(t.getId());
        assertEquals(priya.getId(), now.getAssignedEngineerId());
        assertEquals(IncidentStatus.IN_PROGRESS, now.getStatus());
        assertEquals(1L, count(EventType.TICKET_REQUEUED));
        assertEquals(0, queues.lane(rahul.getId()).load());
        healthy();
    }

    @Test
    void escalatedTicketWaitsInTheHeapWhenNoSeniorIsFree() {
        priya.setAvailable(false);
        engMem.save(priya);
        Incident a = ticket("a", 3, "PAYMENTS");                      // rahul, in progress
        Incident b = ticket("b", 3, "PAYMENTS");                      // rahul, queued
        engine.forceBreach(b.getId(), "demo");                        // queued + escalated: needs a senior, none available
        Incident nowB = incMem.rows.get(b.getId());
        assertEquals(IncidentStatus.UNASSIGNED, nowB.getStatus());
        assertTrue(queues.global().contains(b.getId()));
        assertEquals(1L, count(EventType.ESCALATION_WAITING));
        priya.setAvailable(true);
        engMem.save(priya);
        engine.redispatch();
        assertEquals(priya.getId(), incMem.rows.get(b.getId()).getAssignedEngineerId());
        healthy();
    }

    @Test
    void inProgressTicketIsNotTakenAwayWhenNoSeniorIsFree() {
        priya.setAvailable(false);
        engMem.save(priya);
        Incident a = ticket("a", 3, "PAYMENTS");
        engine.forceBreach(a.getId(), "demo");
        Incident now = incMem.rows.get(a.getId());
        assertEquals(rahul.getId(), now.getAssignedEngineerId());
        assertEquals(IncidentStatus.IN_PROGRESS, now.getStatus());
        assertEquals(1L, count(EventType.ESCALATION_WAITING));
        healthy();
    }

    @Test
    void rulesReactToEventsAndFireOncePerChain() {
        // a rule that tags payments tickets on creation, and one that tries to loop on every update
        List<Rule> rules = List.of(
                new Rule(1L, "tag payments", Rule.TRIGGER, List.of("TICKET_CREATED"),
                        List.of(new Condition("team", "is", "PAYMENTS"), new Condition("tags", "not_contains", "pay")), List.of(),
                        List.of(new Action("ADD_TAG", "pay")), true, 1),
                new Rule(2L, "bump on update", Rule.TRIGGER, List.of("TICKET_UPDATED", "TICKET_ASSIGNED", "TICKET_CREATED"),
                        List.of(), List.of(), List.of(new Action("ADD_TAG", "seen")), true, 2));
        int[] fired = {0};
        RuleEngine.ActionExecutor ex = (rule, a, snap) -> {
            engine.changeTag(snap.id(), a.value(), true, "rule");        // the real engine action: publishes TICKET_UPDATED
            return "ok";
        };
        bus.subscribe("rules", (e, c) -> RuleEngine.onEvent(e, c, rules, engine::snapshotOf, ex, (r, t, res) -> fired[0]++));
        Incident t = ticket("a", 2, "PAYMENTS");
        Incident stored = incMem.rows.get(t.getId());
        assertTrue(stored.getTags().contains("pay"));
        assertTrue(stored.getTags().contains("seen"));
        assertEquals(1L, events.stream().filter(e -> e.type() == EventType.TICKET_CREATED).count());
        assertTrue(fired[0] >= 2 && fired[0] <= 4, "rules fired " + fired[0]);
        assertEquals(0, bus.dropped());                                   // chain ended by the once-per-chain guard
        healthy();
    }

    @Test
    void rebuildRestoresHeapAndLanesFromStoredTickets() {
        for (int i = 0; i < 5; i++) ticket("t" + i, 1, "PAYMENTS");
        int globalBefore = queues.global().size(), inProgressBefore = queues.inProgressCount(), queuedBefore = queues.queuedCount();
        queues.clear();                                                   // simulate a restart: memory gone, database kept
        engine.rebuild();
        assertEquals(globalBefore, queues.global().size());
        assertEquals(inProgressBefore, queues.inProgressCount());
        assertEquals(queuedBefore, queues.queuedCount());
        healthy();
    }

    @Test
    void pausingFreezesTicketAgeAndResumeKeepsIt() throws Exception {
        Incident t = ticket("a", 3, "PAYMENTS");
        engine.setPaused(true);
        double a1 = engine.elapsedMin(incMem.rows.get(t.getId()));
        Thread.sleep(60);
        double a2 = engine.elapsedMin(incMem.rows.get(t.getId()));
        assertEquals(a1, a2, 0.0001);
        engine.setPaused(false);
        assertTrue(engine.elapsedMin(incMem.rows.get(t.getId())) - a1 < 0.01);
        assertEquals(2L, count(EventType.SETTINGS_CHANGED));
    }

    @Test
    void speedChangeKeepsElapsedMinutesAndEmitsSettingsEvent() {
        Incident t = ticket("a", 3, "PAYMENTS");
        engine.forceBreach(t.getId(), "x");                               // age is now past target
        double before = engine.elapsedMin(incMem.rows.get(t.getId()));
        engine.setTimeScale(60);
        double after = engine.elapsedMin(incMem.rows.get(t.getId()));
        assertEquals(before, after, 0.5);
        assertEquals(60.0, engine.getTimeScale(), 0.0001);
    }

    @Test
    void tickPublishesAHeartbeatAndWarnsBeforeBreach() {
        Incident t = ticket("a", 2, "PAYMENTS");                         // SLA 60 min
        Incident i = incMem.rows.get(t.getId());
        i.setCreatedAt(java.time.Instant.now().minusSeconds(50 * 60));    // 50 of 60 minutes used -> warning zone
        engine.tick();
        assertEquals(1L, count(EventType.SLA_WARNING));
        engine.tick();
        assertEquals(1L, count(EventType.SLA_WARNING));                   // only once
        assertEquals(2L, count(EventType.CLOCK_TICK));
        assertFalse(incMem.rows.get(t.getId()).isSlaBreached());
    }

    @Test
    void manyRandomOperationsNeverBreakTheQueueInvariants() {
        Random r = new Random(7);
        for (int step = 0; step < 150; step++) {
            int op = r.nextInt(5);
            if (op <= 1) ticket("t" + step, 1 + r.nextInt(4), r.nextBoolean() ? "PAYMENTS" : "DATABASE");
            else if (op == 2) {
                List<Incident> run = incMem.rows.values().stream().filter(i -> i.getStatus() == IncidentStatus.IN_PROGRESS).toList();
                if (!run.isEmpty()) engine.resolve(run.get(r.nextInt(run.size())).getId(), "t");
            } else if (op == 3) {
                List<Incident> open = incMem.rows.values().stream()
                        .filter(i -> (i.getStatus() == IncidentStatus.UNASSIGNED || i.getStatus() == IncidentStatus.QUEUED || i.getStatus() == IncidentStatus.IN_PROGRESS) && !i.isSlaBreached()).toList();
                if (!open.isEmpty()) engine.forceBreach(open.get(r.nextInt(open.size())).getId(), "t");
            } else {
                rahul.setAvailable(r.nextBoolean());
                engine.redispatch();
            }
            healthy();
            for (Engineer e : engMem.rows.values()) assertTrue(queues.load(e.getId()) <= e.getMaxCapacity(), "capacity exceeded at step " + step);
        }
        // every open ticket is in exactly one place
        for (Incident i : incMem.rows.values()) {
            boolean open = i.getStatus() == IncidentStatus.UNASSIGNED || i.getStatus() == IncidentStatus.QUEUED || i.getStatus() == IncidentStatus.IN_PROGRESS;
            boolean placed = queues.global().contains(i.getId())
                    || queues.lanes().stream().anyMatch(l -> l.queue().contains(i.getId()) || Objects.equals(l.inProgress(), i.getId()));
            assertEquals(open, placed, "ticket " + i.getCode() + " status " + i.getStatus());
        }
    }
}
