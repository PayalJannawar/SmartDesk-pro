package com.smartdesk.model;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "monitoring_alerts")
@Getter @Setter @NoArgsConstructor
public class MonitoringAlert {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String alertCode;
    private String source;
    private String service;
    private int severity;
    @Column(length = 1000)
    private String description;
    private Instant timestamp = Instant.now();
    private boolean forwarded;
    private Long incidentId;
}
