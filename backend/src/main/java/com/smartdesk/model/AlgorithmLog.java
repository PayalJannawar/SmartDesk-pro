package com.smartdesk.model;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "algorithm_logs")
@Getter @Setter @NoArgsConstructor
public class AlgorithmLog {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String algorithm;
    private String action;
    @Column(length = 2000)
    private String detail;
    private Instant createdAt = Instant.now();
}
