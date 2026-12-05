package com.example.salaryadvance.advance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.employee.EmployeeRepository;
import com.example.salaryadvance.employer.EmployerRepository;
import com.example.salaryadvance.support.TestEmployers;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
class AdvanceRequestRepositoryTest {

    @Autowired
    private AdvanceRequestRepository advanceRequestRepository;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private EmployerRepository employerRepository;

    private Employee employee;

    @BeforeEach
    void setUp() {
        User user = userRepository.save(
                new User("emp@example.com", "hash", Role.EMPLOYEE, Instant.parse("2026-01-01T00:00:00Z")));
        employee = employeeRepository.save(new Employee(
                user,
                TestEmployers.save(employerRepository, "Acme"),
                "E001",
                "Ada Lovelace",
                new BigDecimal("10000.00"),
                true,
                Instant.parse("2026-01-01T00:00:00Z")));
    }

    @Test
    void outstandingSumIncludesOnlyOpenStatuses() {
        Instant now = Instant.parse("2026-02-01T00:00:00Z");
        saveAdvance("k1", new BigDecimal("100.00"), AdvanceStatus.REQUESTED, now);
        saveAdvance("k2", new BigDecimal("200.00"), AdvanceStatus.APPROVED, now);
        saveAdvance("k3", new BigDecimal("300.00"), AdvanceStatus.DISBURSED, now);
        saveAdvance("k4", new BigDecimal("400.00"), AdvanceStatus.REJECTED, now);
        saveAdvance("k5", new BigDecimal("500.00"), AdvanceStatus.REPAID, now);

        BigDecimal sum = advanceRequestRepository.sumAmountByEmployeeIdAndStatusIn(
                employee.getId(),
                EnumSet.of(AdvanceStatus.REQUESTED, AdvanceStatus.APPROVED, AdvanceStatus.DISBURSED));

        assertThat(sum).isEqualByComparingTo("600.00");
    }

    @Test
    void uniqueConstraintOnEmployeeAndIdempotencyKey() {
        Instant now = Instant.parse("2026-02-01T00:00:00Z");
        saveAdvance("same-key", new BigDecimal("100.00"), AdvanceStatus.REQUESTED, now);

        assertThatThrownBy(() -> saveAdvance("same-key", new BigDecimal("150.00"), AdvanceStatus.REQUESTED, now))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void findByUserIdForUpdateReturnsRow() {
        Optional<Employee> locked = employeeRepository.findByUserIdForUpdate(employee.getUser().getId());
        assertThat(locked).isPresent();
        assertThat(locked.get().getFullName()).isEqualTo("Ada Lovelace");
        assertThat(employeeRepository.findByUserIdForUpdate(-1L)).isEmpty();
    }

    private void saveAdvance(String key, BigDecimal amount, AdvanceStatus status, Instant at) {
        advanceRequestRepository.saveAndFlush(new AdvanceRequest(
                employee,
                amount,
                status,
                "reason",
                key,
                "fingerprint-" + key,
                at,
                at));
    }
}
