package com.smartdesk.dsa;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Owns the live routing structures: ONE global max-heap of unassigned tickets and, per engineer, a "lane" =
 * one in-progress ticket + a private priority queue. Holds only (id, label, score) - the database stays the source of truth.
 *
 * Invariant (checked by {@link #consistencyProblems()} and the tests): a ticket id is in AT MOST ONE place -
 * the global heap, exactly one engineer's queue, or exactly one engineer's in-progress slot.
 *
 * Not thread safe; the caller (the engine) serialises access.
 */
public final class DispatchQueues {
    public static final class Lane {
        private Long inProgress;
        private final PriorityHeap queue = new PriorityHeap();

        public Long inProgress() { return inProgress; }
        public void inProgress(Long id) { this.inProgress = id; }
        public PriorityHeap queue() { return queue; }
        /** tickets this engineer is responsible for: the running one + everything waiting */
        public int load() { return queue.size() + (inProgress != null ? 1 : 0); }
    }

    private final PriorityHeap global = new PriorityHeap();
    private final Map<Long, Lane> lanes = new LinkedHashMap<>();

    public PriorityHeap global() { return global; }
    public Lane lane(long engineerId) { return lanes.computeIfAbsent(engineerId, k -> new Lane()); }
    public Collection<Lane> lanes() { return lanes.values(); }
    public Lane laneOrNull(long engineerId) { return lanes.get(engineerId); }
    public int load(long engineerId) { return lane(engineerId).load(); }

    public void clear() {
        global.clear();
        lanes.clear();
    }

    /** Is the ticket waiting in the global heap or in this engineer's queue (not yet in progress)? */
    public boolean isWaiting(long ticketId, Long engineerId) {
        if (global.contains(ticketId)) return true;
        Lane l = engineerId == null ? null : lanes.get(engineerId);
        return l != null && l.queue.contains(ticketId);
    }

    /** Current heap item of a waiting ticket (global heap first, then the owner's queue). */
    public HeapItem find(long ticketId, Long engineerId) {
        HeapItem it = global.get(ticketId);
        if (it == null && engineerId != null) {
            Lane l = lanes.get(engineerId);
            if (l != null) it = l.queue.get(ticketId);
        }
        return it;
    }

    /** Change the score of a waiting ticket and restore heap order; false if it is not waiting (e.g. in progress). */
    public boolean reposition(long ticketId, Long engineerId, double score) {
        if (global.contains(ticketId)) {
            global.update(ticketId, score);
            return true;
        }
        Lane l = engineerId == null ? null : lanes.get(engineerId);
        if (l != null && l.queue.contains(ticketId)) {
            l.queue.update(ticketId, score);
            return true;
        }
        return false;
    }

    /** O(n) restore of heap order after many scores drifted (Floyd heapify), for every structure. */
    public void rebuildAll() {
        global.rebuild();
        for (Lane l : lanes.values()) l.queue.rebuild();
    }

    public int queuedCount() {
        int n = 0;
        for (Lane l : lanes.values()) n += l.queue.size();
        return n;
    }

    public int inProgressCount() {
        int n = 0;
        for (Lane l : lanes.values()) if (l.inProgress != null) n++;
        return n;
    }

    /** Empty list = healthy. Used by tests and by the /api/admin/consistency check. */
    public List<String> consistencyProblems() {
        List<String> problems = new ArrayList<>();
        Map<Long, String> seen = new LinkedHashMap<>();
        for (HeapItem it : global.snapshot()) note(problems, seen, it.id, "global heap");
        for (Map.Entry<Long, Lane> e : lanes.entrySet()) {
            for (HeapItem it : e.getValue().queue.snapshot()) note(problems, seen, it.id, "queue of engineer " + e.getKey());
            if (e.getValue().inProgress != null) note(problems, seen, e.getValue().inProgress, "in-progress of engineer " + e.getKey());
        }
        return problems;
    }

    private static void note(List<String> problems, Map<Long, String> seen, long id, String where) {
        String prev = seen.put(id, where);
        if (prev != null) problems.add("ticket " + id + " is in both '" + prev + "' and '" + where + "'");
    }
}
