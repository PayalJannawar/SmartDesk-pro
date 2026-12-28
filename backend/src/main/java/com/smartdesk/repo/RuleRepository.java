package com.smartdesk.repo;

import com.smartdesk.model.RuleEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RuleRepository extends JpaRepository<RuleEntity, Long> {
    List<RuleEntity> findAllByOrderByPositionAscIdAsc();
}
