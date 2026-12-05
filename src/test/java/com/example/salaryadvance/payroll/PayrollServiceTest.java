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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
    @Autowired
    private PayrollRunRepository payrollRunRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;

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

    @Test
    void concurrentLoserReturnsWinnersSummaryAndLeavesNoPartialSettlement() throws Exception {
        String month = "2026-11";
        CountDownLatch winnerInserted = new CountDownLatch(1);
        CountDownLatch releaseWinner = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // The "winner" holds an uncommitted payroll_runs row, so the service under test loses the unique race.
            Future<Long> winner = pool.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                PayrollRun run = payrollRunRepository.saveAndFlush(
                        new PayrollRun(employerA, month, 7, new BigDecimal("123.45"), Instant.now()));
                winnerInserted.countDown();
                awaitQuietly(releaseWinner);
                return run.getId();
            }));
            assertThat(winnerInserted.await(10, TimeUnit.SECONDS)).isTrue();

            Future<PayrollRunResponse> loser = pool.submit(() -> payrollService.run(employerA.getId(), month));
            Thread.sleep(300); // let the loser reach its insert and block on the winner's unique key
            releaseWinner.countDown();

            Long winnerId = winner.get(10, TimeUnit.SECONDS);
            PayrollRunResponse response = loser.get(10, TimeUnit.SECONDS);

            assertThat(response.replay()).isTrue();
            assertThat(response.id()).isEqualTo(winnerId);
            assertThat(response.settledCount()).isEqualTo(7);
            assertThat(response.totalAmount()).isEqualByComparingTo("123.45");
        } finally {
            releaseWinner.countDown();
            pool.shutdownNow();
        }
        // The loser's settlement rolled back as a whole: no advance flipped, no history row written.
        assertThat(advanceRequestRepository.findById(disbursedA.getId()).orElseThrow().getStatus())
                .isEqualTo(AdvanceStatus.DISBURSED);
        assertThat(historyRepository.findByAdvanceIdOrderByChangedAtAsc(disbursedA.getId()))
                .noneMatch(h -> h.getToStatus() == AdvanceStatus.REPAID);
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private Employee employee(String email, Employer employer, String code) {
        User user = userRepository.save(new User(
                email, passwordEncoder.encode("password123"), Role.EMPLOYEE, Instant.now()));
        return employeeRepository.save(new Employee(
                user, employer, code, "Name", new BigDecimal("10000.00"), true, Instant.now()));
    }
}
