package com.smartdesk.event;

import java.util.Set;

/**
 * Immutable copy of a ticket at one moment. Events carry a snapshot so subscribers never have to call back into
 * the engine (which would create a dependency cycle) and never see a half-updated ticket.
 *
 * ageMin / solvedAgeMin are VIRTUAL minutes (they follow the SLA clock: speed-up and pause apply).
 * solvedAgeMin is -1 while the ticket is not solved.
 */
public record TicketSnapshot(long id, String code, String title, String status, String priority, int severity,
                             String type, String team, String service, String source, Set<String> tags,
                             Long customerId, Long engineerId, String engineerName, int escalationLevel,
                             boolean slaBreached, double ageMin, double solvedAgeMin) {}
