package com.smartdesk.model;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "incidents")
@Getter @Setter @NoArgsConstructor
public class Incident {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String code;
    private String title;
    @Column(length = 4000)
    private String description;
    /** CUSTOMER | MONITORING | AGENT */
    private String source;
    private String category;
    private String service;
    private String application;
    private String location;
    private int severity;
    private String team;
    @Enumerated(EnumType.STRING)
    private IncidentStatus status = IncidentStatus.UNASSIGNED;
    private int slaTargetMin;
    private int estMinutes;
    private double priorityScore;
    private boolean slaBreached;
    private boolean slaWarned;
    private int escalationLevel;
    private Long customerId;
    private String customerName;
    private Long alertId;
    private Long createdById;
    private Long assignedEngineerId;
    private String assignedEngineerName;
    private Instant createdAt = Instant.now();
    private Instant startedAt;
    private Instant resolvedAt;
    private Instant closedAt;
    /** virtual minutes from creation to resolution (set when resolved) */
    private double resolutionMin;

    // Zendesk-style ticket fields
    private String ticketType;      // Question | Incident | Problem | Task
    private String tags;            // space separated, lower case
    private String holdReason;      // null = none, CUSTOMER = Pending (waiting for requester), THIRD_PARTY = On-hold

    // computed on the fly for the UI (not stored): SLA minutes left, clock speed (0 = paused) and server time
    @Transient private double slaRemainingMin;
    @Transient private double slaScale;
    @Transient private long serverNow;
    @Transient private String zdStatus;     // New | Open | Pending | On-hold | Solved | Closed
    @Transient private String zdPriority;   // Low | Normal | High | Urgent
}
