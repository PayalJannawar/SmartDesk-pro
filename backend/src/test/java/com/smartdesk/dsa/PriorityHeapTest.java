package com.smartdesk.dsa;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import org.junit.jupiter.api.Test;

class PriorityHeapTest {
    @Test
    void extractsInDescendingScoreOrderAndOldestWinsTies() {
        PriorityHeap h = new PriorityHeap();
        h.insert(new HeapItem(1, "a", 10, 1));
        h.insert(new HeapItem(2, "b", 30, 2));
        h.insert(new HeapItem(3, "c", 30, 3));
        h.insert(new HeapItem(4, "d", 20, 4));
        assertEquals(2L, h.extractMax().id);   // 30, older
        assertEquals(3L, h.extractMax().id);
        assertEquals(4L, h.extractMax().id);
        assertEquals(1L, h.extractMax().id);
        assertTrue(h.isEmpty());
    }

    @Test
    void updateAndRemoveKeepHeapValid() {
        PriorityHeap h = new PriorityHeap();
        for (int i = 1; i <= 20; i++) h.insert(new HeapItem(i, "x" + i, i, i));
        assertTrue(h.update(3, 1000));
        assertEquals(3L, h.peek().id);
        assertTrue(h.update(3, -5));
        assertTrue(h.isValid());
        assertEquals(10L, h.remove(10).id);
        assertFalse(h.contains(10));
        assertNull(h.remove(10));
        assertFalse(h.update(10, 1));
        assertTrue(h.isValid());
    }

    @Test
    void randomOperationsMatchSortedOrder() {
        Random r = new Random(42);
        PriorityHeap h = new PriorityHeap();
        for (int i = 1; i <= 500; i++) h.insert(new HeapItem(i, "x", r.nextInt(1000), i));
        for (int i = 0; i < 200; i++) h.update(1 + r.nextInt(500), r.nextInt(1000));
        assertTrue(h.isValid());
        double prev = Double.MAX_VALUE;
        while (!h.isEmpty()) {
            double s = h.extractMax().score;
            assertTrue(s <= prev, "heap order violated");
            prev = s;
        }
    }

    @Test
    void rebuildRestoresOrderAfterScoresDrift() {
        PriorityHeap h = new PriorityHeap();
        for (int i = 1; i <= 15; i++) h.insert(new HeapItem(i, "x", i, i));
        for (HeapItem it : h.snapshot()) it.score = 100 - it.id;   // mutate behind the heap's back
        assertFalse(h.isValid());
        h.rebuild();
        assertTrue(h.isValid());
        assertEquals(1L, h.peek().id);
    }
}
