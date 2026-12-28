package com.smartdesk.dsa;

import com.smartdesk.dsa.GreedyAssigner.EngineerView;
import com.smartdesk.dsa.RoutingStrategies.Strategy;
import java.util.*;
import java.util.function.Supplier;

/**
 * Discrete-event (1 simulated minute per step) simulator that replays the SAME stream of tickets through several routing
 * configurations and reports wait time, SLA breaches, skill mismatches and load spread.
 *
 * It exists to answer "is the smart routing actually better than round robin?" with numbers instead of claims.
 * The result depends on the ASSUMPTIONS below (see {@link #ASSUMPTIONS}); they are returned with the numbers on purpose.
 */
public final class RoutingSimulator {
    private RoutingSimulator() {}

    public enum QueueOrder {
        OLDEST_FIRST("oldest first"), PRIORITY_THEN_OLDEST("priority, then oldest"), SOONEST_SLA("soonest SLA breach"), SMART_SCORE("smart priority score (heap)");
        public final String label;
        QueueOrder(String l) { label = l; }
    }

    public record Config(String label, Supplier<Strategy> strategy, QueueOrder order) {}

    public record Metrics(String label, String strategy, String order, double avgWait, double p90Wait, double sev12AvgWait,
                          double slaBreachPct, double sev12BreachPct, double skillMismatchPct, double loadStdDev, double avgResolution) {}

    public record Result(List<Metrics> rows, int tickets, int durationMin, int runs, long seed, List<String> assumptions) {}

    public static final List<String> ASSUMPTIONS = List.of(
            "Tickets arrive at random times over the period; severity mix 10% / 20% / 40% / 30% for Sev-1..4.",
            "Handling time: Sev-1 ~40 min, Sev-2 ~30, Sev-3 ~20, Sev-4 ~12 (with +-40% noise).",
            "An engineer without the ticket's skill needs 1.5x as long. Experience changes speed by about -3% per year (max 10).",
            "Each engineer works one ticket at a time and has a bounded queue (capacity, including the one in progress).",
            "SLA = resolution target 30 / 60 / 240 / 480 min for Sev-1..4. No escalations are simulated, so reserving senior engineers for escalations only costs capacity here.",
            "Every configuration sees exactly the same ticket stream; results are averaged over several random seeds.");

    // ---------------------------------------------------------------- roster (the demo engineers)
    record Spec(long id, String name, Set<String> skills, int years, int capacity, boolean senior) {}

    static List<Spec> roster() {
        return List.of(
                new Spec(1, "Rahul", Set.of("PAYMENTS", "DATABASE"), 4, 5, false),
                new Spec(2, "Priya", Set.of("CORE_BANKING", "DATABASE", "PAYMENTS"), 9, 5, true),
                new Spec(3, "Amit", Set.of("NETWORK", "INFRA"), 5, 5, false),
                new Spec(4, "Sneha", Set.of("APPLICATION", "SECURITY"), 3, 4, false),
                new Spec(5, "Vikram", Set.of("SECURITY", "NETWORK", "CORE_BANKING", "INFRA"), 12, 5, true),
                new Spec(6, "Neha", Set.of("APPLICATION", "PAYMENTS"), 2, 4, false));
    }

    private static final String[] TEAMS = {"PAYMENTS", "PAYMENTS", "PAYMENTS", "CORE_BANKING", "CORE_BANKING", "DATABASE", "DATABASE", "NETWORK", "INFRA", "APPLICATION", "APPLICATION", "SECURITY"};
    private static final double[] BASE = {0, 40, 30, 20, 12};

    record Spec2(int arrival, String team, int severity, int impact, double base) {}

    static List<Spec2> stream(int n, int duration, long seed) {
        Random r = new Random(seed);
        List<Spec2> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double x = r.nextDouble();
            int sev = x < 0.10 ? 1 : x < 0.30 ? 2 : x < 0.70 ? 3 : 4;
            out.add(new Spec2(r.nextInt(duration), TEAMS[r.nextInt(TEAMS.length)], sev, r.nextInt(6), BASE[sev] * (0.6 + 0.8 * r.nextDouble())));
        }
        out.sort(Comparator.comparingInt(Spec2::arrival));
        return out;
    }

    // ---------------------------------------------------------------- configurations compared
    public static List<Config> defaultConfigs() {
        return List.of(
                new Config("Round robin + oldest first", RoutingStrategies.RoundRobin::new, QueueOrder.OLDEST_FIRST),
                new Config("Most spare capacity + oldest first (Zendesk Team-style)", RoutingStrategies.SpareCapacity::new, QueueOrder.OLDEST_FIRST),
                new Config("Most spare capacity + priority order (Zendesk Professional-style)", RoutingStrategies.SpareCapacity::new, QueueOrder.PRIORITY_THEN_OLDEST),
                new Config("Smart score + heap priority (this project)", RoutingStrategies.Smart::new, QueueOrder.SMART_SCORE),
                new Config("Smart score + heap priority, seniors NOT reserved", () -> new RoutingStrategies.Smart(false), QueueOrder.SMART_SCORE));
    }

    // ---------------------------------------------------------------- simulation internals
    private static final class T {
        final Spec2 s; int start = -1, done = -1; boolean mismatch;
        T(Spec2 s) { this.s = s; }
        int target() { return SlaEngine.targetMinutes(s.severity()); }
    }

    private static final class E {
        final Spec sp; final List<T> queue = new ArrayList<>(); T cur; int finishAt; int handled;
        E(Spec sp) { this.sp = sp; }
        int load() { return queue.size() + (cur != null ? 1 : 0); }
    }

    private static Comparator<T> cmp(QueueOrder o, int now) {
        return switch (o) {
            case OLDEST_FIRST -> Comparator.comparingInt((T t) -> t.s.arrival());
            case PRIORITY_THEN_OLDEST -> Comparator.comparingInt((T t) -> t.s.severity()).thenComparingInt(t -> t.s.arrival());
            case SOONEST_SLA -> Comparator.comparingDouble((T t) -> t.target() - (now - t.s.arrival())).thenComparingInt(t -> t.s.arrival());
            case SMART_SCORE -> Comparator.comparingDouble((T t) -> -PriorityScorer.score(t.s.severity(), t.target(), now - t.s.arrival(), t.s.impact(), 0)).thenComparingInt(t -> t.s.arrival());
        };
    }

    private static T top(List<T> l, QueueOrder o, int now) { return Collections.min(l, cmp(o, now)); }

    private static Run runOne(Config cfg, List<Spec2> stream) {
        Strategy strat = cfg.strategy().get();
        List<E> engs = new ArrayList<>();
        for (Spec s : roster()) engs.add(new E(s));
        List<T> all = new ArrayList<>(), waiting = new ArrayList<>();
        for (Spec2 s : stream) all.add(new T(s));
        int next = 0, done = 0, t = 0;
        while (done < all.size() && t < 100000) {
            for (E e : engs) if (e.cur != null && e.finishAt <= t) { e.cur.done = t; e.cur = null; e.handled++; done++; }
            while (next < all.size() && all.get(next).s.arrival() <= t) waiting.add(all.get(next++));
            while (!waiting.isEmpty()) {                                  // global heap -> greedy / strategy
                T head = top(waiting, cfg.order(), t);
                List<EngineerView> views = new ArrayList<>();
                for (E e : engs) views.add(new EngineerView(e.sp.id(), e.sp.name(), e.sp.skills(), e.sp.years(), e.sp.capacity(), e.load(), true, e.sp.senior()));
                var d = strat.choose(head.s.team(), head.s.severity(), 0, views);
                if (d.chosen() == null) break;                            // head waits (same as the real system)
                waiting.remove(head);
                for (E e : engs) if (e.sp.id() == d.chosen().id()) { e.queue.add(head); head.mismatch = !e.sp.skills().contains(head.s.team()); }
                strat.onAssigned(d.chosen().id());
            }
            for (E e : engs) {                                            // idle engineers pull Queue[0]
                if (e.cur == null && !e.queue.isEmpty()) {
                    T x = top(e.queue, cfg.order(), t);
                    e.queue.remove(x);
                    e.cur = x;
                    x.start = t;
                    double f = (x.mismatch ? 1.5 : 1.0) * (1.2 - 0.03 * Math.min(e.sp.years(), 10));
                    e.finishAt = t + Math.max(1, (int) Math.round(x.s.base() * f));
                }
            }
            t++;
        }
        return new Run(all, engs.stream().mapToInt(e -> e.handled).toArray());
    }

    private record Run(List<T> tickets, int[] handled) {}

    // ---------------------------------------------------------------- public API
    public static Result compare(int tickets, int durationMin, int runs, long seed) {
        tickets = Math.max(10, Math.min(tickets, 2000));
        durationMin = Math.max(60, Math.min(durationMin, 5000));
        runs = Math.max(1, Math.min(runs, 100));
        List<Config> configs = defaultConfigs();
        double[][] acc = new double[configs.size()][9];
        for (int r = 0; r < runs; r++) {
            List<Spec2> s = stream(tickets, durationMin, seed + r);
            for (int c = 0; c < configs.size(); c++) {
                Run run = runOne(configs.get(c), s);
                double[] m = measure(run.tickets(), run.handled());
                for (int k = 0; k < m.length; k++) acc[c][k] += m[k] / runs;
            }
        }
        List<Metrics> rows = new ArrayList<>();
        for (int c = 0; c < configs.size(); c++) {
            Strategy st = configs.get(c).strategy().get();
            double[] a = acc[c];
            rows.add(new Metrics(configs.get(c).label(), st.label(), configs.get(c).order().label, r1(a[0]), r1(a[1]), r1(a[2]), r1(a[3]), r1(a[4]), r1(a[5]), r1(a[6]), r1(a[7])));
        }
        return new Result(rows, tickets, durationMin, runs, seed, ASSUMPTIONS);
    }

    static double[] measure(List<T> res, int[] handled) {
        int n = res.size(), s12 = 0, breach = 0, breach12 = 0, mism = 0;
        double wait = 0, wait12 = 0, resol = 0;
        double[] waits = new double[n];
        for (int i = 0; i < n; i++) {
            T t = res.get(i);
            double w = t.start - t.s.arrival(), rs = t.done - t.s.arrival();
            waits[i] = w; wait += w; resol += rs;
            boolean b = rs > t.target();
            if (b) breach++;
            if (t.mismatch) mism++;
            if (t.s.severity() <= 2) { s12++; wait12 += w; if (b) breach12++; }
        }
        Arrays.sort(waits);
        double mean = Arrays.stream(handled).average().orElse(0), var = 0;
        for (int h : handled) var += (h - mean) * (h - mean);
        double sd = Math.sqrt(var / Math.max(1, handled.length));
        return new double[]{wait / n, waits[(int) Math.min(n - 1, Math.ceil(n * 0.9) - 1)], s12 == 0 ? 0 : wait12 / s12,
                100.0 * breach / n, s12 == 0 ? 0 : 100.0 * breach12 / s12, 100.0 * mism / n, sd, resol / n, 0};
    }

    private static double r1(double v) { return Math.round(v * 10.0) / 10.0; }
}
