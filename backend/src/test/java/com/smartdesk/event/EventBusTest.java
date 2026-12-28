package com.smartdesk.event;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EventBusTest {
    static TicketSnapshot snap(long id) {
        return new TicketSnapshot(id, "INC-" + (1000 + id), "t", "Open", "Normal", 3, "Incident", "APP", "svc", "WEB",
                java.util.Set.of(), 1L, null, null, 0, false, 0, -1);
    }

    @Test
    void subscribersRunInRegistrationOrder() {
        EventBus bus = new EventBus();
        List<String> seen = new ArrayList<>();
        bus.subscribe("a", (e, c) -> seen.add("a"));
        bus.subscribe("b", (e, c) -> seen.add("b"));
        bus.publish(TicketEvent.of(EventType.TICKET_CREATED, snap(1)));
        assertEquals(List.of("a", "b"), seen);
    }

    @Test
    void failingSubscriberDoesNotStopOthersOrPublisher() {
        List<String> errors = new ArrayList<>();
        EventBus bus = new EventBus(8, (who, t) -> errors.add(who));
        List<String> seen = new ArrayList<>();
        bus.subscribe("bad", (e, c) -> { throw new IllegalStateException("boom"); });
        bus.subscribe("good", (e, c) -> seen.add("ok"));
        bus.publish(TicketEvent.of(EventType.TICKET_CREATED, snap(1)));
        assertEquals(List.of("bad"), errors);
        assertEquals(List.of("ok"), seen);
    }

    @Test
    void childEventsAreHandledBreadthFirstAfterCurrentEventReachedEverybody() {
        EventBus bus = new EventBus();
        List<String> seen = new ArrayList<>();
        bus.subscribe("first", (e, c) -> {
            seen.add("first:" + e.type());
            if (e.type() == EventType.TICKET_CREATED) bus.publish(TicketEvent.of(EventType.TICKET_UPDATED, snap(1)));
        });
        bus.subscribe("second", (e, c) -> seen.add("second:" + e.type()));
        bus.publish(TicketEvent.of(EventType.TICKET_CREATED, snap(1)));
        assertEquals(List.of("first:TICKET_CREATED", "second:TICKET_CREATED", "first:TICKET_UPDATED", "second:TICKET_UPDATED"), seen);
    }

    @Test
    void endlessChainIsCutAtMaxDepth() {
        EventBus bus = new EventBus(3, (w, t) -> {});
        int[] n = {0};
        bus.subscribe("loop", (e, c) -> { n[0]++; bus.publish(TicketEvent.of(EventType.TICKET_UPDATED, snap(1))); });
        bus.publish(TicketEvent.of(EventType.TICKET_UPDATED, snap(1)));
        assertEquals(4, n[0]);            // depth 0,1,2,3 delivered; depth 4 dropped
        assertEquals(1, bus.dropped());
    }

    @Test
    void chainStateIsSharedByChildrenButNotBetweenRoots() {
        EventBus bus = new EventBus();
        List<Boolean> firsts = new ArrayList<>();
        bus.subscribe("s", (e, c) -> {
            firsts.add(c.firstTime("k"));
            if (e.type() == EventType.TICKET_CREATED) bus.publish(TicketEvent.of(EventType.TICKET_UPDATED, snap(1)));
        });
        bus.publish(TicketEvent.of(EventType.TICKET_CREATED, snap(1)));
        bus.publish(TicketEvent.of(EventType.TICKET_CREATED, snap(1)));
        assertEquals(List.of(true, false, true, false), firsts);
    }

    @Test
    void busIsUsableAgainAfterASubscriberFailure() {
        EventBus bus = new EventBus(8, (w, t) -> {});
        int[] n = {0};
        bus.subscribe("s", (e, c) -> { n[0]++; if (n[0] == 1) throw new RuntimeException("x"); });
        bus.publish(TicketEvent.of(EventType.TICKET_CREATED, snap(1)));
        bus.publish(TicketEvent.of(EventType.TICKET_CREATED, snap(1)));
        assertEquals(2, n[0]);
        assertEquals(2, bus.delivered());
    }
}
