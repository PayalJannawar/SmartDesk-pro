package com.smartdesk.repo;

import com.smartdesk.model.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    List<Notification> findTop50ByUserIdOrderByIdDesc(Long userId);
    long countByUserIdAndSeenFalse(Long userId);
    List<Notification> findByUserIdAndSeenFalse(Long userId);
}
