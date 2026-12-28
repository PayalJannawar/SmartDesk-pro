package com.smartdesk.dsa;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DispatchQueuesTest {
    @Test
    void loadCountsQueuedPlusInProgress() {
        DispatchQueues q = new DispatchQueues();
        q.lane(7).queue().insert(new HeapItem(1, "a", 1, 1));
        q.lane(7).inProgress(2L);
        assertEquals(2, q.load(7));
        assertEquals(0, q.load(8));
        assertEquals(1, q.queuedCount());
        assertEquals(1, q.inProgressCount());
    }

    @Test
    void repositionWorksInGlobalAndLaneAndReportsInProgress() {
        DispatchQueues q = new DispatchQueues();
        q.global().insert(new HeapItem(1, "g", 5, 1));
        q.lane(7).queue().insert(new HeapItem(2, "l1", 5, 2));
        q.lane(7).queue().insert(new HeapItem(3, "l2", 6, 3));
        assertTrue(q.reposition(1, null, 9));
        assertTrue(q.reposition(2, 7L, 50));
        assertEquals(2L, q.lane(7).queue().peek().id);
        assertFalse(q.reposition(99, 7L, 1));
        assertTrue(q.isWaiting(2, 7L));
        assertFalse(q.isWaiting(2, 8L));
    }

    @Test
    void consistencyCheckFindsATicketInTwoPlaces() {
        DispatchQueues q = new DispatchQueues();
        assertTrue(q.consistencyProblems().isEmpty());
        q.global().insert(new HeapItem(1, "g", 5, 1));
        q.lane(7).queue().insert(new HeapItem(1, "dup", 5, 2));
        assertEquals(1, q.consistencyProblems().size());
        q.lane(7).queue().remove(1);
        q.lane(7).inProgress(1L);
        assertEquals(1, q.consistencyProblems().size());
    }

    @Test
    void clearEmptiesEverything() {
        DispatchQueues q = new DispatchQueues();
        q.global().insert(new HeapItem(1, "g", 5, 1));
        q.lane(1).inProgress(4L);
        q.clear();
        assertEquals(0, q.queuedCount() + q.global().size() + q.inProgressCount());
    }
}
