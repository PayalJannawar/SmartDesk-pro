package com.smartdesk.model;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A saved business rule. Conditions and actions are stored as JSON text (they are only ever read and written as a whole). */
@Entity
@Table(name = "business_rules")
@Getter @Setter @NoArgsConstructor
public class RuleEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(length = 120)
    private String name;
    /** TRIGGER | AUTOMATION */
    private String kind;
    /** comma separated EventType names (triggers only) */
    @Column(length = 1000)
    private String events;
    @Column(length = 4000)
    private String allJson;
    @Column(length = 4000)
    private String anyJson;
    @Column(length = 4000)
    private String actionsJson;
    private boolean active = true;
    @Column(name = "sort_order")
    private int position;
    private long fireCount;
    private Instant lastFiredAt;
    private Instant createdAt = Instant.now();
}
