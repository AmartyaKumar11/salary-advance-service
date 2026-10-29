package com.example.salaryadvance.payroll;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.salaryadvance.advance.AdvanceRequest;
import com.example.salaryadvance.advance.AdvanceRequestRepository;
import com.example.salaryadvance.advance.AdvanceStatus;
import com.example.salaryadvance.advance.AdvanceStatusHistoryRepository;
import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.employee.EmployeeRepository;
import com.example.salaryadvance.employer.Employer;
import com.example.salaryadvance.employer.EmployerRepository;
import com.example.salaryadvance.payroll.dto.PayrollRunResponse;
import com.example.salaryadvance.support.TestEmployers;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class PayrollServiceTest {

    @Autowired
    private PayrollService payrollService;
    @Autowired
    private EmployerRepository employerRepository;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private AdvanceRequestRepository advanceRequestRepository;
    @Autowired
    private AdvanceStatusHistoryRepository historyRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Employer employerA;
    private Employer employerB;
    private AdvanceRequest disbursedA;
    private AdvanceRequest disbursedB;

    @BeforeEach
    void setUp() {
        String suffix = String.valueOf(System.nanoTime());
        employerA = TestEmployers.save(employerRepository, "PayA-" + suffix);
        employerB = TestEmployers.save(employerRepository, "PayB-" + suffix);

        Employee empA = employee("a-" + suffix + "@ex.com", employerA, "A1");
        Employee empB = employee("b-" + suffix + "@ex.com", employerB, "B1");

        Instant now = Instant.now();
        disbursedA = advanceRequestRepository.save(new AdvanceRequest(
                empA, new BigDecimal("200.00"), AdvanceStatus.DISBURSED, "a", "k-a", "fp-a", now, now));
        advanceRequestRepository.save(new AdvanceRequest(
                empA, new BigDecimal("100.00"), AdvanceStatus.APPROVED, "a2", "k-a2", "fp-a2", now, now));
        disbursedB = advanceRequestRepository.save(new AdvanceRequest(
                empB, new BigDecimal("300.00"), AdvanceStatus.DISBURSED, "b", "k-b", "fp-b", now, now));
    }

    @Test
    void settlesOnlyTargetEmployerAndIsIdempotent() {
        PayrollRunResponse first = payrollService.run(employerA.getId(), "2026-10");
        assertThat(first.replay()).isFalse();
        assertThat(first.settledCount()).isEqualTo(1);
        assertThat(first.totalAmount()).isEqualByComparingTo("200.00");

        assertThat(advanceRequestRepository.findById(disbursedA.getId()).orElseThrow().getStatus())
                .isEqualTo(AdvanceStatus.REPAID);
        assertThat(advanceRequestRepository.findById(disbursedB.getId()).orElseThrow().getStatus())
                .isEqualTo(AdvanceStatus.DISBURSED);
        Long systemUserId = userRepository.findByEmail(SystemActor.EMAIL).orElseThrow().getId();
        assertThat(historyRepository.findByAdvanceIdOrderByChangedAtAsc(disbursedA.getId()))
                .anyMatch(h -> h.getToStatus() == AdvanceStatus.REPAID
                        && h.getChangedBy().getId().equals(systemUserId));

        PayrollRunResponse second = payrollService.run(employerA.getId(), "2026-10");
        assertThat(second.replay()).isTrue();
        assertThat(second.id()).isEqualTo(first.id());
        assertThat(second.settledCount()).isEqualTo(1);
        assertThat(second.totalAmount()).isEqualByComparingTo("200.00");
    }

    private Employee employee(String email, Employer employer, String code) {
        User user = userRepository.save(new User(
                email, passwordEncoder.encode("password123"), Role.EMPLOYEE, Instant.now()));
        return employeeRepository.save(new Employee(
                user, employer, code, "Name", new BigDecimal("10000.00"), true, Instant.now()));
    }
}
