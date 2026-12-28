package com.smartdesk.repo;

import com.smartdesk.model.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface AlgorithmLogRepository extends JpaRepository<AlgorithmLog, Long> {
    List<AlgorithmLog> findTop100ByOrderByIdDesc();
}
