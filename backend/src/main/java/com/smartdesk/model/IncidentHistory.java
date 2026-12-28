package com.smartdesk.model;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "incident_history")
@Getter @Setter @NoArgsConstructor
public class IncidentHistory {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long incidentId;
    private String type;
    @Column(length = 2000)
    private String message;
    private String actor;
    private Instant createdAt = Instant.now();
}
