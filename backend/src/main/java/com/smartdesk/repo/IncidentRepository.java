package com.smartdesk.repo;

import com.smartdesk.model.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface IncidentRepository extends JpaRepository<Incident, Long> {
    List<Incident> findByStatusIn(Collection<IncidentStatus> statuses);
    List<Incident> findByStatusNot(IncidentStatus status);
    List<Incident> findByCustomerIdOrderByIdDesc(Long customerId);
    List<Incident> findByAssignedEngineerIdOrderByIdDesc(Long engineerId);
    List<Incident> findTop300ByOrderByIdDesc();
}
