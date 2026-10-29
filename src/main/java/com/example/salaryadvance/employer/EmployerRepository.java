package com.example.salaryadvance.employer;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmployerRepository extends JpaRepository<Employer, Long> {

    boolean existsByNameIgnoreCase(String name);

    Optional<Employer> findByNameIgnoreCase(String name);

    @Query("""
            select e from Employer e
            where (:active is null or e.active = :active)
            """)
    Page<Employer> search(@Param("active") Boolean active, Pageable pageable);

    List<Employer> findByPayrollDayAndActiveTrue(int payrollDay);
}
