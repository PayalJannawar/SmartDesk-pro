package com.smartdesk.event;

import java.util.Map;

/**
 * A fact that already happened. {@code ticket} is null for engine-wide events (SETTINGS_CHANGED, REDISPATCHED, CLOCK_TICK);
 * {@code data} carries event specific details (e.g. the escalation reason) and is never null.
 */
public record TicketEvent(EventType type, long ticketId, TicketSnapshot ticket, Map<String, Object> data) {
    public TicketEvent {
        data = data == null ? Map.of() : Map.copyOf(data);
    }

    public static TicketEvent of(EventType type, TicketSnapshot t) { return new TicketEvent(type, t.id(), t, Map.of()); }
    public static TicketEvent of(EventType type, TicketSnapshot t, Map<String, Object> data) { return new TicketEvent(type, t.id(), t, data); }
    public static TicketEvent system(EventType type) { return new TicketEvent(type, 0L, null, Map.of()); }
}
