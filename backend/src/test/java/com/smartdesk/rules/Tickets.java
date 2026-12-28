package com.smartdesk.rules;

import com.smartdesk.event.TicketSnapshot;
import com.smartdesk.event.*;
import java.util.Set;

/** Test helper: builds ticket snapshots. */
final class Tickets {
    private Tickets() {}

    static TicketSnapshot base() {
        return new TicketSnapshot(1, "INC-1001", "Login fails", "Open", "Normal", 3, "Incident", "APP", "auth", "WEB",
                Set.of(), 5L, null, null, 0, false, 0, -1);
    }

    static TicketSnapshot with(String status, String priority, String team, String source, Set<String> tags, int esc, double ageMin, double solvedAgeMin) {
        return new TicketSnapshot(1, "INC-1001", "Login fails", status, priority, 3, "Incident", team, "auth", source, tags, 5L, null, null, esc, false, ageMin, solvedAgeMin);
    }

    /** A fresh root context, captured from a real bus (the constructor is package-private on purpose). */
    static EventContext ctx() {
        EventContext[] box = new EventContext[1];
        EventBus bus = new EventBus();
        bus.subscribe("capture", (e, c) -> box[0] = c);
        bus.publish(TicketEvent.system(EventType.CLOCK_TICK));
        return box[0];
    }
}
