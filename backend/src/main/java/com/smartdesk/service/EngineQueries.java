package com.smartdesk.service;

import com.smartdesk.dsa.*;
import com.smartdesk.model.*;
import com.smartdesk.repo.*;
import java.util.*;
import org.springframework.stereotype.Service;

/**
 * THE READ SIDE: snapshots of the live structures for the Admin / Engineer screens and the algorithm visualisation.
 * Every method runs inside {@link SmartDeskEngine#exclusive}, i.e. under the same lock as the writers, so a snapshot
 * never shows a ticket half-way between the heap and an engineer's queue. Nothing here changes any state.
 */
@Service
public class EngineQueries {
    private final SmartDeskEngine engine;
    private final IncidentRepository incidents;
    private final EngineerRepository engineers;
    private final ServiceNodeRepository serviceNodes;
    private final DispatchQueues queues;
    private final SlaClock clock;
    private final ServiceGraph graph;

    public EngineQueries(SmartDeskEngine engine, IncidentRepository incidents, EngineerRepository engineers,
                         ServiceNodeRepository serviceNodes, DispatchQueues queues, SlaClock clock, ServiceGraph graph) {
        this.engine = engine;
        this.incidents = incidents;
        this.engineers = engineers;
        this.serviceNodes = serviceNodes;
        this.queues = queues;
        this.clock = clock;
        this.graph = graph;
    }

    /** One ticket as a flat map (score may be overridden with the heap's current value). */
    public Map<String, Object> brief(Incident inc, Double score) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", inc.getId());
        m.put("code", inc.getCode());
        m.put("title", inc.getTitle());
        m.put("severity", inc.getSeverity());
        m.put("service", inc.getService());
        m.put("team", inc.getTeam());
        m.put("status", inc.getStatus());
        m.put("score", Math.round((score != null ? score : inc.getPriorityScore()) * 10) / 10.0);
        m.put("estMinutes", inc.getEstMinutes());
        m.put("slaTargetMin", inc.getSlaTargetMin());
        m.put("slaBreached", inc.isSlaBreached());
        m.put("escalationLevel", inc.getEscalationLevel());
        m.put("createdAt", inc.getCreatedAt().toString());
        m.put("slaRemainingMin", Math.round(SlaEngine.remaining(inc.getSlaTargetMin(), engine.elapsedMin(inc)) * 10) / 10.0);
        m.put("slaScale", clock.paused() ? 0 : clock.scale());
        m.put("zdStatus", TicketVocabulary.status(inc));
        m.put("zdPriority", TicketVocabulary.priority(inc.getSeverity()));
        m.put("serverNow", System.currentTimeMillis());
        return m;
    }

    /** Fills the transient fields the UI uses for the live SLA countdown. */
    public void decorate(Incident i) {
        i.setZdStatus(TicketVocabulary.status(i));
        i.setZdPriority(TicketVocabulary.priority(i.getSeverity()));
        i.setSlaRemainingMin(Math.round(SlaEngine.remaining(i.getSlaTargetMin(), engine.elapsedMin(i)) * 10) / 10.0);
        i.setSlaScale(clock.paused() ? 0 : clock.scale());
        i.setServerNow(System.currentTimeMillis());
    }

    public Map<String, Object> heapSnapshot() {
        return engine.exclusive(() -> {
            List<Map<String, Object>> items = new ArrayList<>();
            int idx = 0;
            for (HeapItem it : queues.global().snapshot()) {
                Incident inc = incidents.findById(it.id).orElse(null);
                Map<String, Object> m;
                if (inc != null) {
                    m = brief(inc, it.score);
                } else {
                    m = new LinkedHashMap<>();
                    m.put("id", it.id);
                    m.put("code", it.label);
                    m.put("score", it.score);
                }
                m.put("index", idx++);
                items.add(m);
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("size", queues.global().size());
            out.put("items", items);
            out.put("lastComparisons", queues.global().comparisons);
            out.put("lastSwaps", queues.global().swaps);
            return out;
        });
    }

    public List<Map<String, Object>> workloads() {
        return engine.exclusive(() -> {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Engineer e : engineers.findAll()) {
                DispatchQueues.Lane lane = queues.lane(e.getId());
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", e.getId());
                m.put("name", e.getName());
                m.put("skills", SmartDeskEngine.skillSet(e));
                m.put("experienceYears", e.getExperienceYears());
                m.put("senior", e.isSenior());
                m.put("available", e.isAvailable());
                m.put("capacity", e.getMaxCapacity());
                m.put("load", lane.load());
                m.put("shiftMinutesLeft", e.getShiftMinutesLeft());
                m.put("inProgress", lane.inProgress() == null ? null : incidents.findById(lane.inProgress()).map(i -> brief(i, null)).orElse(null));
                List<Map<String, Object>> q = new ArrayList<>();
                for (HeapItem it : lane.queue().sortedView()) incidents.findById(it.id).ifPresent(i -> q.add(brief(i, it.score)));
                m.put("queue", q);
                out.add(m);
            }
            return out;
        });
    }

    public Map<String, Object> openCounts() {
        return engine.exclusive(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("heap", queues.global().size());
            m.put("queued", queues.queuedCount());
            m.put("inProgress", queues.inProgressCount());
            return m;
        });
    }

    /** Healthy = empty list: no ticket is in two structures at once. Exposed for demos ("prove the invariant"). */
    public List<String> consistencyProblems() { return engine.exclusive(queues::consistencyProblems); }

    public Map<String, Object> graphSnapshot() {
        return engine.exclusive(() -> {
            List<Map<String, Object>> nodes = new ArrayList<>();
            for (ServiceNode n : serviceNodes.findAll()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", n.getName());
                m.put("tier", n.getTier());
                m.put("impactCount", graph.impactCount(n.getName()));
                nodes.add(m);
            }
            List<Map<String, String>> edges = new ArrayList<>();
            for (String[] e : graph.edges()) edges.add(Map.of("from", e[0], "to", e[1]));
            return Map.<String, Object>of("nodes", nodes, "edges", edges);
        });
    }

    public Map<String, Object> impactOf(String service) {
        return engine.exclusive(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("service", service);
            m.put("known", graph.has(service));
            if (graph.has(service)) {
                m.put("impact", graph.impact(service));
                m.put("rootCauses", graph.rootCauseCandidates(service));
                m.put("topological", graph.topologicalOrder());
            }
            return m;
        });
    }

    /** 0/1 knapsack over an engineer's queue: which tickets fit best in the minutes left of the shift. */
    public ShiftOptimizer.Result optimizeFor(Long engineerId, Integer minutes) {
        return engine.exclusive(() -> {
            Engineer e = engineers.findById(engineerId).orElseThrow(() -> new IllegalArgumentException("Unknown engineer"));
            List<ShiftOptimizer.Task> tasks = new ArrayList<>();
            for (HeapItem it : queues.lane(engineerId).queue().sortedView()) {
                Incident inc = incidents.findById(it.id).orElse(null);
                if (inc != null) tasks.add(new ShiftOptimizer.Task(inc.getId(), inc.getCode() + " " + shorten(inc.getTitle()), Math.max(5, inc.getEstMinutes()), it.score));
            }
            return ShiftOptimizer.optimize(tasks, minutes != null ? minutes : e.getShiftMinutesLeft());
        });
    }

    private static String shorten(String s) { return s == null ? "" : s.length() > 40 ? s.substring(0, 37) + "..." : s; }
}
