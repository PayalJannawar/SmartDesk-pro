package com.smartdesk.service;

import com.smartdesk.event.EventBus;
import com.smartdesk.event.EventContext;
import com.smartdesk.event.TicketEvent;
import com.smartdesk.event.TicketSnapshot;
import com.smartdesk.model.Role;

/** Turns ticket events into in-app notifications (customer, engineer, admins). The engine knows nothing about this class. */
public class NotificationSubscriber implements EventBus.Subscriber {
    private final Notifier notifier;

    public NotificationSubscriber(Notifier notifier) { this.notifier = notifier; }

    @Override
    public void on(TicketEvent e, EventContext ctx) {
        TicketSnapshot t = e.ticket();
        if (t == null) return;
        switch (e.type()) {
            case TICKET_CREATED -> {
                notifier.toCustomer(t.customerId(), "TICKET_CREATED", "Ticket " + t.code() + " created: " + t.title(), t.id());
                if (t.severity() == 1) notifier.toRole(Role.ADMIN, "CRITICAL_INCIDENT", "New Critical Incident " + t.code() + ": " + t.title(), t.id());
            }
            case TICKET_ASSIGNED -> {
                boolean esc = t.escalationLevel() > 0;
                notifier.toEngineer(t.engineerId(), esc ? "ESCALATED_TICKET" : "NEW_ASSIGNMENT",
                        (esc ? "Escalated ticket " : "New assignment ") + t.code() + ": " + t.title(), t.id());
                notifier.toCustomer(t.customerId(), "ENGINEER_ASSIGNED", t.engineerName() + " has been assigned to " + t.code(), t.id());
                int load = num(e, "load"), cap = num(e, "capacity");
                if (cap > 0 && load >= cap)
                    notifier.toRole(Role.ADMIN, "ENGINEER_OVERLOADED", t.engineerName() + " is now at full capacity (" + load + "/" + cap + ")", t.id());
            }
            case TICKET_SOLVED -> notifier.toCustomer(t.customerId(), "ISSUE_RESOLVED", "Your issue " + t.code() + " has been resolved", t.id());
            case TICKET_ESCALATED -> {
                boolean auto = Boolean.TRUE.equals(e.data().get("auto"));
                notifier.toRole(Role.ADMIN, auto ? "SLA_BREACHED" : "ESCALATED", (auto ? "SLA breached: " : "Escalated: ") + t.code() + " - " + t.title(), t.id());
                notifier.toEngineer(t.engineerId(), "ESCALATED_TICKET", "Ticket " + t.code() + " was escalated" + (auto ? " (SLA breach)" : ""), t.id());
            }
            case ESCALATION_WAITING -> notifier.toRole(Role.ADMIN, "ESCALATION_WAITING", String.valueOf(e.data().get("message")), t.id());
            case SLA_WARNING -> notifier.toEngineer(t.engineerId(), "SLA_WARNING", String.valueOf(e.data().get("message")), t.id());
            default -> { }
        }
    }

    private static int num(TicketEvent e, String key) {
        return e.data().get(key) instanceof Number n ? n.intValue() : 0;
    }
}
