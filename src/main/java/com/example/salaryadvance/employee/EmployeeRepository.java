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
    @Query("select e from Employee e where e.user.id = :userId")
    Optional<Employee> findByUserIdForUpdate(@Param("userId") Long userId);

    @Query("""
            select e from Employee e
            where (:employerId is null or e.employer.id = :employerId)
              and (:active is null or e.active = :active)
            """)
    Page<Employee> search(
            @Param("employerId") Long employerId,
            @Param("active") Boolean active,
            Pageable pageable);
}
