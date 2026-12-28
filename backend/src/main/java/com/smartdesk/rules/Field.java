package com.smartdesk.rules;

import com.smartdesk.event.TicketSnapshot;
import java.util.Locale;
import java.util.Set;

/** The ticket properties a condition can look at. {@code key} is the name used in the API / database. */
public enum Field {
    STATUS("status", Kind.TEXT), PRIORITY("priority", Kind.TEXT), SEVERITY("severity", Kind.NUMBER),
    TYPE("type", Kind.TEXT), TEAM("team", Kind.TEXT), SERVICE("service", Kind.TEXT), SOURCE("source", Kind.TEXT),
    TITLE("title", Kind.TEXT), TAGS("tags", Kind.SET), ASSIGNED("assigned", Kind.BOOL),
    ESCALATION_LEVEL("escalation_level", Kind.NUMBER), SLA_BREACHED("sla_breached", Kind.BOOL),
    /** time based: only automations may use them (triggers run on events, not on the clock) */
    HOURS_SINCE_CREATED("hours_since_created", Kind.HOURS), HOURS_SINCE_SOLVED("hours_since_solved", Kind.HOURS);

    public enum Kind { TEXT, NUMBER, SET, BOOL, HOURS }

    public final String key;
    public final Kind kind;

    Field(String key, Kind kind) {
        this.key = key;
        this.kind = kind;
    }

    public boolean timeBased() { return kind == Kind.HOURS; }

    public static Field byKey(String key) {
        if (key != null) for (Field f : values()) if (f.key.equals(key.trim().toLowerCase(Locale.ROOT))) return f;
        return null;
    }

    /** Value of this field for a ticket: String, Double, Boolean or Set<String>; null = "does not exist (yet)". */
    public Object read(TicketSnapshot t) {
        return switch (this) {
            case STATUS -> t.status();
            case PRIORITY -> t.priority();
            case SEVERITY -> (double) t.severity();
            case TYPE -> t.type();
            case TEAM -> t.team();
            case SERVICE -> t.service();
            case SOURCE -> t.source();
            case TITLE -> t.title();
            case TAGS -> t.tags() == null ? Set.<String>of() : t.tags();
            case ASSIGNED -> t.engineerId() != null;
            case ESCALATION_LEVEL -> (double) t.escalationLevel();
            case SLA_BREACHED -> t.slaBreached();
            case HOURS_SINCE_CREATED -> t.ageMin() / 60.0;
            case HOURS_SINCE_SOLVED -> t.solvedAgeMin() < 0 ? null : t.solvedAgeMin() / 60.0;
        };
    }
}
