package com.smartdesk.event;

import java.util.HashSet;
import java.util.Set;

/**
 * Causality of one event. A ROOT event (published while nothing is being dispatched, e.g. an API call or the
 * scheduler) starts a new chain at depth 0. An event published by a subscriber while it handles another event is
 * its CHILD: depth + 1 and the SAME {@code chain} set. Rules use the chain to fire at most once per ticket per chain.
 */
public final class EventContext {
    private final int depth;
    private final Set<String> chain;

    EventContext(int depth, Set<String> chain) {
        this.depth = depth;
        this.chain = chain;
    }

    static EventContext root() { return new EventContext(0, new HashSet<>()); }
    EventContext child() { return new EventContext(depth + 1, chain); }

    public int depth() { return depth; }

    /** Marks a key as used in this chain; false if it was already used. */
    public boolean firstTime(String key) { return chain.add(key); }
}
