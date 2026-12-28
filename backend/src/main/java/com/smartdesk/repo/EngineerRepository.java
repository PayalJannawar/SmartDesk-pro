package com.smartdesk.repo;

import com.smartdesk.model.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface EngineerRepository extends JpaRepository<Engineer, Long> {
    Optional<Engineer> findByUserId(Long userId);
}
