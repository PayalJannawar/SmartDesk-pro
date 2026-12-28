package com.smartdesk.repo;

import com.smartdesk.model.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface CustomerRepository extends JpaRepository<Customer, Long> {
    Optional<Customer> findByUserId(Long userId);

    @Query("select c from Customer c where lower(c.name) like lower(concat('%', :q, '%')) "
         + "or lower(c.accountNo) like lower(concat('%', :q, '%')) "
         + "or lower(c.email) like lower(concat('%', :q, '%')) "
         + "or c.phone like concat('%', :q, '%')")
    List<Customer> search(@Param("q") String q);
}
