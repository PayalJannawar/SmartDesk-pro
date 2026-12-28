package com.smartdesk.dsa;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Array-backed binary MAX-heap with an index map (id -> array position).
 *
 * Complexities
 *   insert      O(log n)
 *   extractMax  O(log n)
 *   peek        O(1)
 *   update(key) O(log n)   (possible because of the position map)
 *   remove(id)  O(log n)
 *   rebuild     O(n)       (Floyd's bottom-up heapify, used when every score drifts with time)
 *
 * It is used twice: once as the GLOBAL heap of unassigned incidents and once per engineer
 * as that engineer's priority queue.
 */
public class PriorityHeap {
    private final ArrayList<HeapItem> a = new ArrayList<>();
    private final Map<Long, Integer> pos = new HashMap<>();

    /** Statistics of the most recent operation - shown in the visualisation. */
    public int comparisons;
    public int swaps;
    public final List<int[]> swapLog = new ArrayList<>();

    private boolean better(HeapItem x, HeapItem y) {
        comparisons++;
        if (x.score != y.score) return x.score > y.score;
        return x.seq < y.seq;
    }

    private void resetStats() {
        comparisons = 0;
        swaps = 0;
        swapLog.clear();
    }

    public int size() { return a.size(); }
    public boolean isEmpty() { return a.isEmpty(); }
    public boolean contains(long id) { return pos.containsKey(id); }
    public HeapItem peek() { return a.isEmpty() ? null : a.get(0); }

    public HeapItem get(long id) {
        Integer i = pos.get(id);
        return i == null ? null : a.get(i);
    }

    public void insert(HeapItem it) {
        resetStats();
        a.add(it);
        pos.put(it.id, a.size() - 1);
        siftUp(a.size() - 1);
    }

    public HeapItem extractMax() {
        resetStats();
        if (a.isEmpty()) return null;
        HeapItem top = a.get(0);
        removeAt(0);
        return top;
    }

    public HeapItem remove(long id) {
        resetStats();
        Integer i = pos.get(id);
        if (i == null) return null;
        HeapItem it = a.get(i);
        removeAt(i);
        return it;
    }

    /** Change the score of an element and restore the heap property. */
    public boolean update(long id, double newScore) {
        resetStats();
        Integer i = pos.get(id);
        if (i == null) return false;
        a.get(i).score = newScore;
        siftUp(i);
        siftDown(pos.get(id));
        return true;
    }

    /** Re-heapify after many scores were mutated in place. O(n). */
    public void rebuild() {
        resetStats();
        for (int i = a.size() / 2 - 1; i >= 0; i--) siftDown(i);
    }

    /** Array snapshot (level order) - the tree is implicit: children of i are 2i+1 and 2i+2. */
    public List<HeapItem> snapshot() { return new ArrayList<>(a); }

    /** Items in extraction order, without modifying this heap. O(n log n). */
    public List<HeapItem> sortedView() {
        PriorityHeap copy = new PriorityHeap();
        for (HeapItem it : a) copy.insert(it);
        List<HeapItem> out = new ArrayList<>();
        while (!copy.isEmpty()) out.add(copy.extractMax());
        return out;
    }

    public void clear() {
        a.clear();
        pos.clear();
    }

    /** Verifies the max-heap invariant (used by the self test). */
    public boolean isValid() {
        for (int i = 1; i < a.size(); i++) {
            HeapItem p = a.get((i - 1) / 2), c = a.get(i);
            if (c.score > p.score) return false;
        }
        return true;
    }

    private void removeAt(int i) {
        int last = a.size() - 1;
        HeapItem removed = a.get(i);
        if (i != last) swap(i, last);
        a.remove(last);
        pos.remove(removed.id);
        if (i < a.size()) {
            siftDown(i);
            siftUp(i);
        }
    }

    private int siftUp(int i) {
        while (i > 0) {
            int p = (i - 1) / 2;
            if (better(a.get(i), a.get(p))) {
                swap(i, p);
                i = p;
            } else break;
        }
        return i;
    }

    private void siftDown(int i) {
        int n = a.size();
        while (true) {
            int l = 2 * i + 1, r = l + 1, best = i;
            if (l < n && better(a.get(l), a.get(best))) best = l;
            if (r < n && better(a.get(r), a.get(best))) best = r;
            if (best == i) return;
            swap(i, best);
            i = best;
        }
    }

    private void swap(int i, int j) {
        HeapItem x = a.get(i), y = a.get(j);
        a.set(i, y);
        a.set(j, x);
        pos.put(y.id, i);
        pos.put(x.id, j);
        swaps++;
        swapLog.add(new int[]{i, j});
    }
}
