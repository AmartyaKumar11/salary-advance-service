package com.example.salaryadvance.payroll;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PayrollRunRepository extends JpaRepository<PayrollRun, Long> {

    Optional<PayrollRun> findByEmployerIdAndMonth(Long employerId, String month);
}
