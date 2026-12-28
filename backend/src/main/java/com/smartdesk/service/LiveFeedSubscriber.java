package com.smartdesk.service;

import com.smartdesk.event.EventBus;
import com.smartdesk.event.EventContext;
import com.smartdesk.event.TicketEvent;
import java.util.Map;

/** Pushes "something changed" to every open browser over STOMP so the screens redraw without polling. */
public class LiveFeedSubscriber implements EventBus.Subscriber {
    private final Notifier notifier;

    public LiveFeedSubscriber(Notifier notifier) { this.notifier = notifier; }

    @Override
    public void on(TicketEvent e, EventContext ctx) {
        switch (e.type()) {
            case CLOCK_TICK -> notifier.publish("/topic/tick", e.data());
            default -> notifier.publish("/topic/incidents", Map.of("type", name(e), "id", e.ticketId()));
        }
    }

    private static String name(TicketEvent e) {
        return switch (e.type()) {
            case TICKET_CREATED -> "created";
            case TICKET_UPDATED -> "updated";
            case TICKET_ASSIGNED -> "assigned";
            case TICKET_STARTED -> "started";
            case TICKET_REQUEUED -> "requeued";
            case TICKET_SOLVED -> "resolved";
            case TICKET_CLOSED -> "closed";
            case TICKET_ESCALATED -> "escalated";
            case ESCALATION_WAITING -> "escalation_waiting";
            case SLA_WARNING -> "sla_warning";
            case TICKET_DISPATCHED -> "dispatched";
            case SETTINGS_CHANGED -> "settings";
            case REDISPATCHED -> "redispatch";
            case CLOCK_TICK -> "tick";
        };
    }
}
