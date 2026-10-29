package com.example.salaryadvance.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.salaryadvance.advance.AdvanceRequest;
import com.example.salaryadvance.advance.AdvanceRequestRepository;
import com.example.salaryadvance.advance.AdvanceStatus;
import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.employee.EmployeeRepository;
import com.example.salaryadvance.employer.Employer;
import com.example.salaryadvance.employer.EmployerRepository;
import com.example.salaryadvance.report.dto.EmployerSummary;
import com.example.salaryadvance.report.dto.FrequentRequester;
import com.example.salaryadvance.support.TestEmployers;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
class ReportRepositoryTest {

    @Autowired
    private AdvanceRequestRepository advanceRequestRepository;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private EmployerRepository employerRepository;

    @Test
    void aggregatesByEmployerAndFrequentRequesters() {
        Instant now = Instant.now();
        Employer acme = TestEmployers.save(employerRepository, "Acme");
        Employer beta = TestEmployers.save(employerRepository, "Beta");
        Employee e1 = employee("a@example.com", acme, "A1", "Ada");
        Employee e2 = employee("b@example.com", acme, "A2", "Bob");
        Employee e3 = employee("c@example.com", beta, "B1", "Cara");

        saveAdvance(e1, "100.00", AdvanceStatus.REQUESTED, now, "k1");
        saveAdvance(e1, "200.00", AdvanceStatus.APPROVED, now, "k2");
        saveAdvance(e1, "50.00", AdvanceStatus.REPAID, now.minusSeconds(10), "k3");
        saveAdvance(e2, "300.00", AdvanceStatus.DISBURSED, now, "k4");
        saveAdvance(e3, "400.00", AdvanceStatus.REJECTED, now, "k5");

        List<EmployerSummary> employers = advanceRequestRepository.summarizeByEmployer();
        assertThat(employers).hasSize(2);

        EmployerSummary acmeSummary = employers.stream()
                .filter(s -> s.employerId().equals(acme.getId()))
                .findFirst()
                .orElseThrow();
        assertThat(acmeSummary.employerName()).isEqualTo("Acme");
        assertThat(acmeSummary.totalRequests()).isEqualTo(4);
        assertThat(acmeSummary.totalAmount()).isEqualByComparingTo("650.00");
        assertThat(acmeSummary.requestedCount()).isEqualTo(1);
        assertThat(acmeSummary.approvedCount()).isEqualTo(1);
        assertThat(acmeSummary.disbursedCount()).isEqualTo(1);
        assertThat(acmeSummary.repaidCount()).isEqualTo(1);

        List<FrequentRequester> frequent =
                advanceRequestRepository.findFrequentRequesters(now.minusSeconds(3600), 2);
        assertThat(frequent).extracting(FrequentRequester::employeeId).containsExactly(e1.getId());
        assertThat(frequent.getFirst().requestCount()).isEqualTo(3);
        assertThat(frequent.getFirst().employerId()).isEqualTo(acme.getId());
    }

    private Employee employee(String email, Employer employer, String code, String name) {
        User user = userRepository.save(new User(email, "hash", Role.EMPLOYEE, Instant.parse("2026-01-01T00:00:00Z")));
        return employeeRepository.save(new Employee(
                user, employer, code, name, new BigDecimal("10000.00"), true, Instant.parse("2026-01-01T00:00:00Z")));
    }

    private void saveAdvance(Employee employee, String amount, AdvanceStatus status, Instant at, String key) {
        advanceRequestRepository.saveAndFlush(new AdvanceRequest(
                employee,
                new BigDecimal(amount),
                status,
                "r",
                key,
                "fp-" + key,
                at,
                at));
    }
}
