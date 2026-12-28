package com.smartdesk.event;

/** Everything that can happen to a ticket (or to the engine) that someone else may want to react to. */
public enum EventType {
    TICKET_CREATED, TICKET_UPDATED, TICKET_ASSIGNED, TICKET_STARTED, TICKET_REQUEUED,
    TICKET_SOLVED, TICKET_CLOSED, TICKET_ESCALATED, ESCALATION_WAITING, SLA_WARNING,
    /** manual "dispatch next" step from the demo console */
    TICKET_DISPATCHED,
    /** engine settings changed (speed, pause, strategy...) - no ticket attached */
    SETTINGS_CHANGED,
    /** waiting tickets were pushed through the router again - no single ticket attached */
    REDISPATCHED,
    /** heartbeat of the SLA clock (every few seconds) - no ticket attached */
    CLOCK_TICK
}
