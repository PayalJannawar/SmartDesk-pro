package com.smartdesk.dsa;

import java.util.*;

/**
 * Directed service-dependency graph stored as an adjacency list.
 * Edge  A -> B  means "B depends on A" (a failure of A propagates to B).
 *
 *   Customer Database -> Core Banking -> UPI -> Mobile Banking
 *
 * Impact analysis = BFS from the failed service (levels = hops away).   O(V+E)
 * Root-cause candidates = reverse BFS over the transposed graph.        O(V+E)
 * Topological order = Kahn's algorithm (also detects cycles).           O(V+E)
 */
public class ServiceGraph {
    private final Map<String, List<String>> adj = new LinkedHashMap<>();
    private final Map<String, List<String>> radj = new LinkedHashMap<>();

    public record Impact(String root, List<String> order, Map<String, Integer> level, List<String[]> treeEdges) {}

    public void clear() {
        adj.clear();
        radj.clear();
    }

    public void addService(String s) {
        adj.computeIfAbsent(s, k -> new ArrayList<>());
        radj.computeIfAbsent(s, k -> new ArrayList<>());
    }

    public void addDependency(String upstream, String dependent) {
        addService(upstream);
        addService(dependent);
        if (!adj.get(upstream).contains(dependent)) {
            adj.get(upstream).add(dependent);
            radj.get(dependent).add(upstream);
        }
    }

    public Set<String> nodes() { return adj.keySet(); }

    public List<String[]> edges() {
        List<String[]> out = new ArrayList<>();
        adj.forEach((u, vs) -> vs.forEach(v -> out.add(new String[]{u, v})));
        return out;
    }

    public boolean has(String s) { return adj.containsKey(s); }

    /** BFS over dependants. Root is level 0. */
    public Impact impact(String failed) {
        return bfs(adj, failed);
    }

    /** Number of services (excluding itself) that are transitively affected. */
    public int impactCount(String failed) {
        if (!has(failed)) return 0;
        return impact(failed).order().size() - 1;
    }

    /** What the failing service itself depends on (possible root causes). */
    public Impact rootCauseCandidates(String failing) {
        return bfs(radj, failing);
    }

    private Impact bfs(Map<String, List<String>> g, String start) {
        List<String> order = new ArrayList<>();
        Map<String, Integer> level = new LinkedHashMap<>();
        List<String[]> tree = new ArrayList<>();
        if (!g.containsKey(start)) return new Impact(start, order, level, tree);
        Deque<String> q = new ArrayDeque<>();
        q.add(start);
        level.put(start, 0);
        while (!q.isEmpty()) {
            String u = q.poll();
            order.add(u);
            for (String v : g.get(u)) {
                if (!level.containsKey(v)) {
                    level.put(v, level.get(u) + 1);
                    tree.add(new String[]{u, v});
                    q.add(v);
                }
            }
        }
        return new Impact(start, order, level, tree);
    }

    /** Kahn's algorithm. Returns an empty list if the graph contains a cycle. */
    public List<String> topologicalOrder() {
        Map<String, Integer> indeg = new LinkedHashMap<>();
        adj.keySet().forEach(k -> indeg.put(k, radj.get(k).size()));
        Deque<String> q = new ArrayDeque<>();
        indeg.forEach((k, d) -> { if (d == 0) q.add(k); });
        List<String> out = new ArrayList<>();
        while (!q.isEmpty()) {
            String u = q.poll();
            out.add(u);
            for (String v : adj.get(u)) if (indeg.merge(v, -1, Integer::sum) == 0) q.add(v);
        }
        return out.size() == adj.size() ? out : new ArrayList<>();
    }
}
