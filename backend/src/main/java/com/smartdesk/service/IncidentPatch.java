package com.smartdesk.service;

/** Fields an agent may edit on an existing ticket; null = unchanged. */
public record IncidentPatch(String title, String description, String category, String service, String application,
                            String location, Integer severity, String team, Integer slaTargetMin, Integer estMinutes) {}
