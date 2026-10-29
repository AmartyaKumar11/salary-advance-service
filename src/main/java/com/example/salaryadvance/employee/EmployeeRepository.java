package com.example.salaryadvance.employee;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmployeeRepository extends JpaRepository<Employee, Long> {

    Optional<Employee> findByUserId(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Employee e where e.id = :id")
    Optional<Employee> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            select e from Employee e
            where (:employerName is null or lower(e.employerName) = lower(:employerName))
              and (:active is null or e.active = :active)
            """)
    Page<Employee> search(
            @Param("employerName") String employerName,
            @Param("active") Boolean active,
            Pageable pageable);
}
