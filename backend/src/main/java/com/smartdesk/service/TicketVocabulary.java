package com.smartdesk.service;

import com.smartdesk.model.Incident;
import com.smartdesk.model.IncidentStatus;
import java.util.LinkedHashSet;
import java.util.Set;

/** Maps the internal ticket model to the Zendesk-style words the UI and the rules use. Pure functions. */
public final class TicketVocabulary {
    private TicketVocabulary() {}

    /** New | Open | Pending | On-hold | Solved | Closed */
    public static String status(Incident i) {
        if (i.getStatus() == IncidentStatus.RESOLVED) return "Solved";
        if (i.getStatus() == IncidentStatus.CLOSED) return "Closed";
        if ("THIRD_PARTY".equals(i.getHoldReason())) return "On-hold";
        if ("CUSTOMER".equals(i.getHoldReason())) return "Pending";
        return i.getStatus() == IncidentStatus.UNASSIGNED ? "New" : "Open";
    }

    /** Sev-1 Urgent, Sev-2 High, Sev-3 Normal, Sev-4 Low */
    public static String priority(int severity) {
        return switch (severity) { case 1 -> "Urgent"; case 2 -> "High"; case 3 -> "Normal"; default -> "Low"; };
    }

    /** Inverse of {@link #priority}; null if the word is unknown. */
    public static Integer severity(String priority) {
        if (priority == null) return null;
        return switch (priority.trim().toLowerCase()) { case "urgent" -> 1; case "high" -> 2; case "normal" -> 3; case "low" -> 4; default -> null; };
    }

    /** Tags are stored space separated, lower case. */
    public static Set<String> tags(String stored) {
        Set<String> out = new LinkedHashSet<>();
        if (stored != null) for (String t : stored.trim().split("\\s+")) if (!t.isBlank()) out.add(t.toLowerCase());
        return out;
    }

    public static String joinTags(Set<String> tags) { return String.join(" ", tags); }
}
