package com.smartdesk.event;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * In-process, synchronous, ordered event bus.
 *
 * Guarantees
 *  - Subscribers are called in registration order.
 *  - A subscriber that throws does not stop the others and never breaks the publisher (the error handler gets it).
 *  - Events published WHILE an event is being handled are queued (breadth-first) and handled after the current
 *    event has reached every subscriber. So the order is deterministic and the stack never grows with the chain.
 *  - Termination: a child event deeper than {@code maxDepth} is dropped (and counted) instead of delivered.
 *  - publish() returns only after the whole cascade has been handled.
 *
 * Threading: NOT thread safe on purpose. The engine publishes only while it holds its own lock, which already
 * serialises all producers; a second lock here would only add a lock-ordering risk.
 *
 * Delivery is at-most-once and not durable: if the JVM dies after the database commit but before delivery, the
 * event is lost. (Production answer: transactional outbox - see ARCHITECTURE.md.)
 */
public final class EventBus {
    public interface Subscriber {
        void on(TicketEvent event, EventContext ctx);
    }

    private record Registration(String name, Subscriber subscriber) {}
    private record Envelope(TicketEvent event, EventContext ctx) {}

    private final List<Registration> subscribers = new ArrayList<>();
    private final ArrayDeque<Envelope> queue = new ArrayDeque<>();
    private final int maxDepth;
    private final BiConsumer<String, Throwable> errorHandler;
    private EventContext current;      // context of the event being handled right now (null = idle)
    private long dropped;
    private long delivered;

    public EventBus(int maxDepth, BiConsumer<String, Throwable> errorHandler) {
        this.maxDepth = maxDepth;
        this.errorHandler = errorHandler;
    }

    public EventBus() { this(8, (who, t) -> System.err.println("event subscriber '" + who + "' failed: " + t)); }

    public void subscribe(String name, Subscriber s) { subscribers.add(new Registration(name, s)); }

    public long dropped() { return dropped; }
    public long delivered() { return delivered; }

    public void publish(TicketEvent event) {
        if (current != null) {                                   // called from inside a subscriber -> child event
            EventContext child = current.child();
            if (child.depth() > maxDepth) { dropped++; return; }
            queue.add(new Envelope(event, child));
            return;
        }
        queue.add(new Envelope(event, EventContext.root()));
        try {
            while (!queue.isEmpty()) {
                Envelope env = queue.poll();
                current = env.ctx();
                for (Registration r : subscribers) {
                    try {
                        r.subscriber().on(env.event(), env.ctx());
                    } catch (Throwable t) {
                        errorHandler.accept(r.name(), t);
                    }
                }
                delivered++;
            }
        } finally {
            current = null;
            queue.clear();
        }
    }
}
