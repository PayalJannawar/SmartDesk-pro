package com.smartdesk.dsa;

import java.util.*;

/**
 * Stand-alone console demo + self test of every algorithm. No Spring, no database.
 *
 *   cd backend && ./run-dsa-demo.sh
 *
 * Handy in the viva: shows each data structure working with printed intermediate states.
 */
public class DsaDemo {
    static int checks = 0;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError("FAILED: " + what);
        System.out.println("   [ok] " + what);
    }

    public static void main(String[] args) {
        heap();
        queuePerEngineer();
        greedy();
        graph();
        trie();
        lcs();
        dp();
        sla();
        predictor();
        routing();
        System.out.println("\nALL " + checks + " CHECKS PASSED");
    }

    static void heap() {
        System.out.println("\n== 1. GLOBAL PRIORITY HEAP (max-heap) ==");
        PriorityHeap h = new PriorityHeap();
        double[] scores = {420, 1210, 650, 910, 300, 1500, 700};
        long id = 1001;
        for (double s : scores) {
            h.insert(new HeapItem(id, "INC-" + id, s, id));
            System.out.printf("insert INC-%d score=%.0f -> array=%s (cmp=%d, swaps=%d)%n", id, s, arr(h), h.comparisons, h.swaps);
            id++;
        }
        check(h.isValid(), "heap property holds after inserts");
        check(h.peek().score == 1500, "peek() returns highest score");
        h.update(1001, 2000);
        check(h.peek().id == 1001, "update-key (SLA ageing) moves INC-1001 to the root");
        List<Double> out = new ArrayList<>();
        while (!h.isEmpty()) out.add(h.extractMax().score);
        System.out.println("extract order = " + out);
        List<Double> sorted = new ArrayList<>(out);
        sorted.sort(Collections.reverseOrder());
        check(out.equals(sorted), "extractMax yields descending order (heap-sort property)");

        // stress test against java.util.PriorityQueue
        Random r = new Random(7);
        PriorityHeap big = new PriorityHeap();
        PriorityQueue<Double> ref = new PriorityQueue<>(Collections.reverseOrder());
        for (int i = 0; i < 2000; i++) {
            double s = r.nextInt(5000);
            big.insert(new HeapItem(i, "x" + i, s, i));
            ref.add(s);
        }
        boolean same = true;
        while (!ref.isEmpty()) same &= ref.poll() == big.extractMax().score;
        check(same, "2000 random inserts match java.util.PriorityQueue");
    }

    static String arr(PriorityHeap h) {
        StringBuilder sb = new StringBuilder("[");
        for (HeapItem i : h.snapshot()) sb.append((long) i.score).append(' ');
        return sb.toString().trim() + "]";
    }

    static void queuePerEngineer() {
        System.out.println("\n== 2. PRIORITY QUEUE PER ENGINEER (re-orders when scores change) ==");
        PriorityHeap q = new PriorityHeap();
        q.insert(new HeapItem(1001, "INC-1001", 400, 1));
        q.insert(new HeapItem(1004, "INC-1004", 500, 2));
        q.insert(new HeapItem(1008, "INC-1008", 300, 3));
        q.insert(new HeapItem(1012, "INC-1012", 200, 4));
        System.out.println("queue = " + labels(q.sortedView()));
        // SLA ticking: scores of everything change -> mutate in place, then O(n) rebuild
        q.get(1012).score = 900;
        q.get(1001).score = 450;
        q.rebuild();
        System.out.println("after SLA decay re-score = " + labels(q.sortedView()));
        check(q.peek().id == 1012 && q.isValid(), "rebuild() restores order after bulk re-score");
    }

    static String labels(List<HeapItem> l) {
        StringBuilder sb = new StringBuilder();
        for (HeapItem i : l) sb.append(i.label).append("(").append((long) i.score).append(") ");
        return sb.toString().trim();
    }

    static void greedy() {
        System.out.println("\n== 3. GREEDY ENGINEER ASSIGNMENT ==");
        List<GreedyAssigner.EngineerView> es = List.of(
                new GreedyAssigner.EngineerView(1, "Rahul", Set.of("PAYMENTS", "APPLICATION"), 6, 5, 3, true, false),
                new GreedyAssigner.EngineerView(2, "Priya", Set.of("PAYMENTS", "DATABASE"), 4, 5, 1, true, false),
                new GreedyAssigner.EngineerView(3, "Vikram", Set.of("PAYMENTS", "CORE_BANKING", "NETWORK"), 12, 5, 4, true, true),
                new GreedyAssigner.EngineerView(4, "Amit", Set.of("NETWORK"), 3, 5, 0, true, false),
                new GreedyAssigner.EngineerView(5, "Sneha", Set.of("PAYMENTS"), 5, 5, 5, true, false));
        var d = GreedyAssigner.choose("PAYMENTS", 2, 0, es);
        d.table().forEach(c -> System.out.printf("   %-7s eligible=%-5s skill=%4.1f work=%5.2f cap=%5.2f exp=%5.2f total=%6.2f %s%n",
                c.name(), c.eligible(), c.skill(), c.workload(), c.capacity(), c.experience(), c.total(), c.reason() == null ? "" : c.reason()));
        check(d.chosen().name().equals("Priya"), "Sev-2 payments ticket goes to Priya (skill + light load)");
        var esc = GreedyAssigner.choose("PAYMENTS", 2, 1, es);
        check(esc.chosen().name().equals("Vikram"), "escalated ticket goes to the SENIOR engineer");
        check(d.table().stream().filter(c -> c.name().equals("Sneha")).findFirst().get().eligible() == false, "full queue => not eligible");
        check(GreedyAssigner.choose("PAYMENTS", 2, 0, List.of(es.get(4))).chosen() == null, "nobody eligible => ticket stays in heap");
        check(!GreedyAssigner.choose("PAYMENTS", 4, 0, es).chosen().name().equals("Vikram"), "Sev-4 ticket does not take a senior while a skilled junior is free");
        var seniorBusy = List.of(
                new GreedyAssigner.EngineerView(1, "Rahul", Set.of("PAYMENTS"), 4, 5, 0, true, false),
                new GreedyAssigner.EngineerView(2, "Vikram", Set.of("CORE_BANKING"), 12, 5, 5, true, true));
        check(GreedyAssigner.choose("CORE_BANKING", 1, 1, seniorBusy).chosen() == null, "escalated ticket waits when every senior is full (no fallback to a junior)");
        var seniorReserve = List.of(
                new GreedyAssigner.EngineerView(1, "Rahul", Set.of("PAYMENTS"), 4, 5, 0, true, false),
                new GreedyAssigner.EngineerView(2, "Vikram", Set.of("CORE_BANKING"), 12, 5, 3, true, true));
        check(GreedyAssigner.choose("CORE_BANKING", 4, 0, seniorReserve).chosen().name().equals("Rahul"), "senior keeps the last 2 slots for escalations");
    }

    static void graph() {
        System.out.println("\n== 4. SERVICE DEPENDENCY GRAPH (BFS impact analysis) ==");
        ServiceGraph g = new ServiceGraph();
        g.addDependency("Customer Database", "Core Banking");
        g.addDependency("Core Banking", "UPI");
        g.addDependency("UPI", "Mobile Banking");
        g.addDependency("Core Banking", "Internet Banking");
        g.addDependency("Network", "Core Banking");
        var imp = g.impact("Core Banking");
        System.out.println("failure of Core Banking -> BFS order " + imp.order() + " levels " + imp.level());
        check(imp.order().equals(List.of("Core Banking", "UPI", "Internet Banking", "Mobile Banking")), "BFS visits dependants level by level");
        check(g.impactCount("Customer Database") == 4, "DB outage impacts 4 downstream services");
        check(g.impactCount("Mobile Banking") == 0, "leaf service impacts nobody");
        System.out.println("root-cause candidates of UPI: " + g.rootCauseCandidates("UPI").order());
        check(g.rootCauseCandidates("UPI").order().contains("Customer Database"), "reverse BFS finds upstream root causes");
        check(!g.topologicalOrder().isEmpty(), "graph is a DAG (Kahn's algorithm)");
        g.addDependency("Mobile Banking", "Customer Database");
        check(g.topologicalOrder().isEmpty(), "cycle detected by Kahn's algorithm");
    }

    static void trie() {
        System.out.println("\n== 5. TRIE knowledge-base search ==");
        Trie t = new Trie();
        String[] titles = {"UPI Timeout", "UPI Failure", "UPI Gateway", "UPI NPCI Issue", "ATM Cash Dispenser Fault", "Database Deadlock", "Mobile App Crash on Login"};
        for (int i = 0; i < titles.length; i++) t.insert(i, titles[i]);
        List<Long> r = t.search("upi");
        r.forEach(i -> System.out.println("   upi -> " + titles[i.intValue()]));
        check(r.size() == 4, "'upi' returns the 4 UPI articles");
        check(t.search("timeout").size() == 1 && t.search("up").size() == 4, "prefix + mid-title word search");
        check(t.search("upi time").size() == 1, "multi-word query intersects");
        check(t.search("zzz").isEmpty(), "no match -> empty");
        t.trace("upi").forEach(s -> System.out.println("   walk " + s.prefix() + " matches=" + s.matches() + " children=" + s.children()));
    }

    static void lcs() {
        System.out.println("\n== 6. LCS similar-incident finder ==");
        Map<Long, String> corpus = new LinkedHashMap<>();
        corpus.put(1021L, "UPI timeout on payment gateway");
        corpus.put(1022L, "ATM cash dispenser not working");
        corpus.put(1023L, "Database deadlock on core banking");
        var m = LcsMatcher.topMatches("UPI timeout", corpus, 3, 0.1);
        m.forEach(x -> System.out.println("   INC-" + x.id() + "  " + x.score() + "%  common=" + x.commonWords()));
        check(m.get(0).id() == 1021, "closest incident is the UPI timeout one");
        check(LcsMatcher.table("ABCBDAB".toCharArray(), "BDCABA".toCharArray())[7][6] == 4, "textbook LCS(ABCBDAB,BDCABA)=4");
        check(LcsMatcher.similarity("same text", "same text") == 1.0, "identical -> 100%");
    }

    static void dp() {
        System.out.println("\n== 7. DYNAMIC PROGRAMMING shift optimiser (0/1 knapsack) ==");
        // tasks listed in the order the priority queue would serve them (highest priority first)
        List<ShiftOptimizer.Task> tasks = List.of(
                new ShiftOptimizer.Task(4, "INC-1070", 90, 1200),
                new ShiftOptimizer.Task(1, "INC-1058", 30, 900),
                new ShiftOptimizer.Task(2, "INC-1060", 60, 800),
                new ShiftOptimizer.Task(3, "INC-1063", 15, 300));
        var r = ShiftOptimizer.optimize(tasks, 120);
        System.out.println("   unit=" + r.unit() + "min cap=" + r.capUnits() + " chosen=" + r.chosen() + " used=" + r.usedMinutes());
        check(r.dpCount() == 3 && r.usedMinutes() == 105, "30+60+15 = 105 min -> 3 tickets beat the single 90 min ticket");
        check(r.fifoCount() == 2, "serving strictly by priority finishes only " + r.fifoCount() + " (90+30) - DP finishes 3");
        check(ShiftOptimizer.optimize(tasks, 10).chosen().isEmpty(), "nothing fits in 10 min");

        // brute force verification on random instances
        Random rnd = new Random(3);
        for (int round = 0; round < 200; round++) {
            int n = 1 + rnd.nextInt(8);
            List<ShiftOptimizer.Task> ts = new ArrayList<>();
            for (int i = 0; i < n; i++) ts.add(new ShiftOptimizer.Task(i, "t" + i, 15 * (1 + rnd.nextInt(6)), rnd.nextInt(1500)));
            int cap = 15 * rnd.nextInt(14);
            var res = ShiftOptimizer.optimize(ts, cap);
            int bestCount = 0;
            for (int mask = 0; mask < (1 << n); mask++) {
                int tm = 0, c = Integer.bitCount(mask);
                for (int i = 0; i < n; i++) if ((mask >> i & 1) == 1) tm += ts.get(i).minutes();
                if (tm <= cap) bestCount = Math.max(bestCount, c);
            }
            if (res.dpCount() != bestCount) throw new AssertionError("DP mismatch round " + round);
        }
        check(true, "DP == brute force on 200 random instances");
    }

    static void sla() {
        System.out.println("\n== SLA ENGINE ==");
        check(SlaEngine.targetMinutes(1) == 30 && SlaEngine.targetMinutes(2) == 60 && SlaEngine.targetMinutes(3) == 240 && SlaEngine.targetMinutes(4) == 480, "targets 30/60/240/480");
        check(SlaEngine.state(30, 31) == SlaEngine.State.BREACHED, "remaining<=0 -> BREACHED -> escalate");
        check(SlaEngine.state(60, 50) == SlaEngine.State.WARNING, "last 25% -> WARNING");
        check(SlaEngine.state(60, 10) == SlaEngine.State.OK, "fresh -> OK");
        double fresh2 = PriorityScorer.score(2, 60, 0, 0, 0), old3 = PriorityScorer.score(3, 240, 240, 0, 0);
        check(old3 > fresh2, "aged Sev-3 (" + old3 + ") overtakes fresh Sev-2 (" + fresh2 + ") - no starvation");
    }

    static void predictor() {
        System.out.println("\n== RULE-BASED PREDICTION ==");
        var p = RuleBasedPredictor.predict("UPI payments are failing with timeout for customers in Pune branch");
        System.out.println("   " + p);
        check(p.service().equals("UPI") && p.team().equals("PAYMENTS") && p.severity() == 2 && p.location().equals("Pune") && p.slaMinutes() == 60, "UPI timeout -> UPI / PAYMENTS / Sev-2 / Pune / 60 min");
        var q = RuleBasedPredictor.predict("Core banking system is down for all customers");
        check(q.severity() == 1 && q.service().equals("Core Banking") && q.slaMinutes() == 30, "CBS down for all -> Sev-1 / 30 min");
        var s = RuleBasedPredictor.predict("How to update my statement email address");
        check(s.severity() == 4, "enquiry -> Sev-4");
    }
    static void routing() {
        System.out.println("\n== ROUTING STRATEGIES + SIMULATOR ==");
        java.util.function.BiFunction<Long, Integer, GreedyAssigner.EngineerView> mk = (id, load) ->
                new GreedyAssigner.EngineerView(id, "E" + id, java.util.Set.of("PAYMENTS"), 3, 5, load, true, false);
        var team = java.util.List.of(mk.apply(1L, 1), mk.apply(2L, 1), mk.apply(3L, 1));

        var rr = new RoutingStrategies.RoundRobin();
        long a = rr.choose("PAYMENTS", 3, 0, team).chosen().id(); rr.onAssigned(a);
        long b = rr.choose("PAYMENTS", 3, 0, team).chosen().id(); rr.onAssigned(b);
        long c = rr.choose("PAYMENTS", 3, 0, team).chosen().id(); rr.onAssigned(c);
        long d = rr.choose("PAYMENTS", 3, 0, team).chosen().id();
        check(a != b && b != c && a != c && d == a, "round robin rotates 1,2,3 then wraps around (" + a + "," + b + "," + c + "," + d + ")");
        long w1 = rr.choose("PAYMENTS", 3, 0, team).chosen().id(), w2 = rr.choose("PAYMENTS", 3, 0, team).chosen().id();
        check(w1 == w2, "what-if choose() does not move the rotation (only onAssigned does)");

        var uneven = java.util.List.of(mk.apply(1L, 4), mk.apply(2L, 1), mk.apply(3L, 3));
        check(new RoutingStrategies.SpareCapacity().choose("PAYMENTS", 3, 0, uneven).chosen().id() == 2L, "spare capacity picks the least loaded agent");

        var sc = new RoutingStrategies.SpareCapacity();
        long t1 = sc.choose("PAYMENTS", 3, 0, team).chosen().id(); sc.onAssigned(t1);
        check(sc.choose("PAYMENTS", 3, 0, team).chosen().id() != t1, "spare-capacity tie goes to the agent who waited longest");

        var skills = java.util.List.of(
                new GreedyAssigner.EngineerView(1, "NoSkill", java.util.Set.of("NETWORK"), 5, 5, 0, true, false),
                new GreedyAssigner.EngineerView(2, "Skilled", java.util.Set.of("PAYMENTS"), 5, 5, 3, true, false));
        check(new RoutingStrategies.SpareCapacity().choose("PAYMENTS", 3, 0, skills).chosen().id() == 2L, "baseline still requires the skill when a skilled agent is free");
        var onlyUnskilled = java.util.List.of(new GreedyAssigner.EngineerView(1, "NoSkill", java.util.Set.of("NETWORK"), 5, 5, 0, true, false));
        check(new RoutingStrategies.RoundRobin().choose("PAYMENTS", 3, 0, onlyUnskilled).chosen() != null, "skills fallback: nobody skilled is eligible -> ticket is still routed");

        var mixed = java.util.List.of(mk.apply(1L, 0),
                new GreedyAssigner.EngineerView(2, "Senior", java.util.Set.of("PAYMENTS"), 9, 5, 3, true, true));
        for (String id : new String[]{"ROUND_ROBIN", "SPARE_CAPACITY", "SMART"})
            check(RoutingStrategies.byId(id).choose("PAYMENTS", 1, 1, mixed).chosen().id() == 2L, id + ": escalated ticket goes to the senior only");
        var full = java.util.List.of(new GreedyAssigner.EngineerView(1, "Full", java.util.Set.of("PAYMENTS"), 9, 2, 2, true, false));
        check(RoutingStrategies.byId("ROUND_ROBIN").choose("PAYMENTS", 3, 0, full).chosen() == null, "nobody with free capacity -> no assignment (ticket waits in the heap)");

        var r1 = RoutingSimulator.compare(60, 480, 3, 11);
        var r2 = RoutingSimulator.compare(60, 480, 3, 11);
        check(r1.rows().equals(r2.rows()), "simulator is deterministic for the same seed");
        check(r1.rows().size() == RoutingSimulator.defaultConfigs().size() && r1.rows().stream().allMatch(m -> m.avgWait() >= 0 && m.slaBreachPct() >= 0 && m.slaBreachPct() <= 100), "every configuration produced sane metrics");
        var light = RoutingSimulator.compare(10, 5000, 2, 5);
        check(light.rows().stream().allMatch(m -> m.avgWait() < 1.0), "with almost no load nobody waits (sanity check)");
    }
}
