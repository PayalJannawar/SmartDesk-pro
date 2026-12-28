package com.smartdesk.web;

import com.smartdesk.dsa.*;
import com.smartdesk.model.Incident;
import com.smartdesk.repo.AlgorithmLogRepository;
import com.smartdesk.repo.IncidentRepository;
import com.smartdesk.service.IncidentService;
import com.smartdesk.service.KnowledgeService;
import com.smartdesk.service.EngineQueries;
import com.smartdesk.service.SmartDeskEngine;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * Data for the Algorithm Visualization page (ADMIN). Every endpoint calls the SAME classes that run the real
 * workflow, so what the examiner sees is the production behaviour - not a mock-up.
 */
@RestController
@RequestMapping("/api/algo")
@RequiredArgsConstructor
public class AlgoController {
    private final SmartDeskEngine engine;
    private final EngineQueries queries;
    private final KnowledgeService knowledge;
    private final IncidentService incidents;
    private final IncidentRepository incidentRepo;
    private final AlgorithmLogRepository logs;

    public record HeapSandboxRequest(List<Double> values) {}
    public record DpTask(String label, int minutes, Double priority) {}
    public record DpRequest(List<DpTask> tasks, int capacity) {}

    /** 1. HEAP - the live global heap as an array (the UI draws the tree: children of i are 2i+1, 2i+2). */
    @GetMapping("/heap")
    public Map<String, Object> heap() { return queries.heapSnapshot(); }

    /** 3. PRIORITY QUEUES - one per engineer. */
    @GetMapping("/queues")
    public List<Map<String, Object>> queues() { return queries.workloads(); }

    /** 2. GREEDY - what-if: score table for a ticket of this team/severity right now (nothing is assigned). */
    @GetMapping("/greedy")
    public GreedyAssigner.Decision greedy(@RequestParam(defaultValue = "PAYMENTS") String team, @RequestParam(defaultValue = "2") int severity,
                                          @RequestParam(defaultValue = "0") int escalation) {
        return engine.simulate(team, severity, escalation);
    }

    /** 4. GRAPH - dependency graph, plus BFS impact analysis and root-cause candidates for one service. */
    @GetMapping("/graph")
    public Map<String, Object> graph() { return queries.graphSnapshot(); }

    @GetMapping("/graph/impact")
    public Map<String, Object> impact(@RequestParam String service) { return queries.impactOf(service); }

    /** 5. TRIE - results plus a step-by-step walk of the prefix. */
    @GetMapping("/trie")
    public Map<String, Object> trie(@RequestParam(defaultValue = "") String q) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("query", q);
        m.put("results", knowledge.search(q));
        String last = Trie.tokens(q).isEmpty() ? "" : Trie.tokens(q).get(Trie.tokens(q).size() - 1);
        m.put("trace", last.isEmpty() ? List.of() : knowledge.trace(last));
        return m;
    }

    /** 6. LCS - top similar incidents, and a word-level DP table for any two sentences. */
    @GetMapping("/lcs/similar")
    public List<Map<String, Object>> similar(@RequestParam Long incidentId) { return incidents.similar(incidentId, 5); }

    @GetMapping("/lcs/compare")
    public Map<String, Object> compare(@RequestParam String a, @RequestParam String b) {
        String[] x = LcsMatcher.normalize(a).isEmpty() ? new String[0] : LcsMatcher.normalize(a).split(" ");
        String[] y = LcsMatcher.normalize(b).isEmpty() ? new String[0] : LcsMatcher.normalize(b).split(" ");
        int[][] dp = LcsMatcher.table(x, y);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("a", x);
        m.put("b", y);
        m.put("table", dp);
        m.put("lcs", LcsMatcher.backtrack(x, y, dp));
        m.put("lcsLength", dp[x.length][y.length]);
        m.put("similarityPct", Math.round(LcsMatcher.similarity(a, b) * 1000) / 10.0);
        return m;
    }

    /** 7. DYNAMIC PROGRAMMING - an engineer's real queue, or a custom task list (e.g. the 30/60/15/90 min example). */
    @GetMapping("/dp")
    public ShiftOptimizer.Result dp(@RequestParam Long engineerId, @RequestParam(required = false) Integer minutes) {
        return queries.optimizeFor(engineerId, minutes);
    }

    @PostMapping("/dp/custom")
    public ShiftOptimizer.Result dpCustom(@RequestBody DpRequest r) {
        List<ShiftOptimizer.Task> tasks = new ArrayList<>();
        int i = 1;
        for (DpTask t : r.tasks()) {
            tasks.add(new ShiftOptimizer.Task(i, t.label() == null || t.label().isBlank() ? "Task " + i : t.label(),
                    Math.max(1, t.minutes()), t.priority() == null ? 100.0 : t.priority()));
            i++;
        }
        return ShiftOptimizer.optimize(tasks, Math.max(0, r.capacity()));
    }

    /** Heap sandbox: insert arbitrary numbers one by one and see every sift-up (great for explaining the heap on a whiteboard). */
    @PostMapping("/heap/sandbox")
    public Map<String, Object> sandbox(@RequestBody HeapSandboxRequest r) {
        PriorityHeap h = new PriorityHeap();
        List<Map<String, Object>> steps = new ArrayList<>();
        long seq = 1;
        for (Double v : r.values() == null ? List.<Double>of() : r.values()) {
            String label = fmt(v);
            h.insert(new HeapItem(seq, label, v, seq));
            seq++;
            steps.add(heapStep("INSERT " + label, h));
        }
        while (!h.isEmpty() && steps.size() < 200) {
            HeapItem top = h.extractMax();
            steps.add(heapStep("EXTRACT-MAX -> " + top.label, h));
        }
        return Map.of("steps", steps);
    }

    private static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }

    private Map<String, Object> heapStep(String action, PriorityHeap h) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("action", action);
        List<Map<String, Object>> arr = new ArrayList<>();
        for (HeapItem it : h.snapshot()) arr.add(Map.of("label", it.label, "score", it.score));
        m.put("heap", arr);
        m.put("comparisons", h.comparisons);
        m.put("swaps", h.swaps);
        m.put("swapLog", h.swapLog);
        return m;
    }

    /** Live feed of everything the algorithms did (also streamed on /topic/algo). */
    @GetMapping("/logs")
    public Object logs() { return logs.findTop100ByOrderByIdDesc(); }

    /** SLA table with the remaining-time formula applied to every open ticket. */
    @GetMapping("/sla")
    public List<Map<String, Object>> sla() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Incident i : incidentRepo.findByStatusIn(List.of(com.smartdesk.model.IncidentStatus.UNASSIGNED,
                com.smartdesk.model.IncidentStatus.QUEUED, com.smartdesk.model.IncidentStatus.IN_PROGRESS))) {
            double el = engine.elapsedMin(i);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", i.getCode());
            m.put("severity", i.getSeverity());
            m.put("target", i.getSlaTargetMin());
            m.put("elapsed", Math.round(el * 10) / 10.0);
            m.put("remaining", Math.round(SlaEngine.remaining(i.getSlaTargetMin(), el) * 10) / 10.0);
            m.put("state", SlaEngine.state(i.getSlaTargetMin(), el));
            m.put("score", Math.round(i.getPriorityScore() * 10) / 10.0);
            out.add(m);
        }
        out.sort(Comparator.comparingDouble(m -> (Double) m.get("remaining")));
        return out;
    }

    // ======================= "enter your own values" endpoints (same classes, custom input) =======================

    public record CustomEngineer(String name, String skills, int experienceYears, int capacity, int load, boolean available, boolean senior) {}
    public record GreedyCustomRequest(String team, int severity, int escalation, List<CustomEngineer> engineers) {}
    public record GraphCustomRequest(List<List<String>> edges, String service) {}
    public record TrieCustomRequest(List<String> titles, String query) {}

    /** GREEDY with engineers typed in by the examiner. */
    @PostMapping("/greedy/custom")
    public GreedyAssigner.Decision greedyCustom(@RequestBody GreedyCustomRequest r) {
        List<GreedyAssigner.EngineerView> v = new ArrayList<>();
        int n = 0;
        for (CustomEngineer e : r.engineers() == null ? List.<CustomEngineer>of() : r.engineers()) {
            n++;
            Set<String> skills = new LinkedHashSet<>();
            if (e.skills() != null) for (String x : e.skills().split(",")) if (!x.isBlank()) skills.add(x.trim().toUpperCase());
            v.add(new GreedyAssigner.EngineerView(n, e.name() == null || e.name().isBlank() ? "Engineer " + n : e.name(), skills,
                    e.experienceYears(), Math.max(1, e.capacity()), Math.max(0, e.load()), e.available(), e.senior()));
        }
        return GreedyAssigner.choose(r.team() == null ? "" : r.team().trim().toUpperCase(), r.severity(), r.escalation(), v);
    }

    /** HEAP KEY + SLA: break the priority score into its parts for any inputs. */
    @GetMapping("/score")
    public Map<String, Object> score(@RequestParam int severity, @RequestParam double elapsed, @RequestParam(defaultValue = "0") int impact,
                                     @RequestParam(defaultValue = "0") int escalation, @RequestParam(required = false) Integer target) {
        int t = target != null && target > 0 ? target : SlaEngine.targetMinutes(severity);
        double total = PriorityScorer.score(severity, t, elapsed, impact, escalation);
        double base = PriorityScorer.severityBase(severity);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("severityBase", base);
        m.put("urgency", Math.round((total - base - 25.0 * impact - 250.0 * escalation) * 10) / 10.0);
        m.put("impactPoints", 25.0 * impact);
        m.put("escalationPoints", 250.0 * escalation);
        m.put("total", Math.round(total * 10) / 10.0);
        m.put("target", t);
        m.put("remaining", Math.round(SlaEngine.remaining(t, elapsed) * 10) / 10.0);
        m.put("state", SlaEngine.state(t, elapsed));
        return m;
    }

    /** GRAPH built from "A > B" lines typed by the examiner. */
    @PostMapping("/graph/custom")
    public Map<String, Object> graphCustom(@RequestBody GraphCustomRequest r) {
        ServiceGraph g = new ServiceGraph();
        for (List<String> e : r.edges() == null ? List.<List<String>>of() : r.edges())
            if (e.size() == 2 && !e.get(0).isBlank() && !e.get(1).isBlank()) g.addDependency(e.get(0).trim(), e.get(1).trim());
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (String n : g.nodes()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", n);
            m.put("tier", "");
            m.put("impactCount", g.impactCount(n));
            nodes.add(m);
        }
        List<Map<String, String>> edges = new ArrayList<>();
        for (String[] e : g.edges()) edges.add(Map.of("from", e[0], "to", e[1]));
        String svc = r.service() != null && g.has(r.service().trim()) ? r.service().trim() : (g.nodes().isEmpty() ? "" : g.nodes().iterator().next());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("graph", Map.of("nodes", nodes, "edges", edges));
        out.put("service", svc);
        out.put("known", g.has(svc));
        if (g.has(svc)) {
            out.put("impact", g.impact(svc));
            out.put("rootCauses", g.rootCauseCandidates(svc));
        }
        return out;
    }

    /** TRIE built from titles typed by the examiner. */
    @PostMapping("/trie/custom")
    public Map<String, Object> trieCustom(@RequestBody TrieCustomRequest r) {
        Trie t = new Trie();
        Map<Long, String> titles = new LinkedHashMap<>();
        long id = 0;
        for (String s : r.titles() == null ? List.<String>of() : r.titles()) if (!s.isBlank()) { id++; titles.put(id, s.trim()); t.insert(id, s.trim()); }
        String q = r.query() == null ? "" : r.query();
        List<Map<String, Object>> res = new ArrayList<>();
        for (Long i : t.search(q)) res.add(Map.of("id", i, "title", titles.get(i)));
        List<String> toks = Trie.tokens(q);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("query", q);
        out.put("results", res);
        out.put("trace", toks.isEmpty() ? List.of() : t.trace(toks.get(toks.size() - 1)));
        return out;
    }

    /** Routing strategies the admin can choose between (round robin / spare capacity / smart). */
    @GetMapping("/strategies")
    public List<Map<String, String>> strategies() {
        List<Map<String, String>> out = new ArrayList<>();
        for (String id : List.of("ROUND_ROBIN", "SPARE_CAPACITY", "SMART")) {
            RoutingStrategies.Strategy st = RoutingStrategies.byId(id);
            out.add(Map.of("id", st.id(), "label", st.label(), "description", st.description()));
        }
        return out;
    }

    /** Replays the same simulated ticket stream through every routing configuration and returns the metrics + assumptions. */
    @GetMapping("/compare")
    public RoutingSimulator.Result compare(@RequestParam(defaultValue = "120") int tickets, @RequestParam(defaultValue = "480") int duration,
                                           @RequestParam(defaultValue = "20") int runs, @RequestParam(defaultValue = "7") long seed) {
        return RoutingSimulator.compare(tickets, duration, runs, seed);
    }
}
