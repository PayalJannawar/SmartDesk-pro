package com.smartdesk.model;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "engineers")
@Getter @Setter @NoArgsConstructor
public class Engineer {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long userId;
    private String name;
    /** comma separated team skills, e.g. PAYMENTS,DATABASE */
    private String skills;
    private int experienceYears;
    private int maxCapacity = 5;
    private boolean available = true;
    private boolean senior;
    private int shiftMinutesLeft = 480;
}
