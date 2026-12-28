package com.smartdesk.model;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "service_dependencies")
@Getter @Setter @NoArgsConstructor
public class ServiceDependency {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String upstream;
    private String dependent;
}
