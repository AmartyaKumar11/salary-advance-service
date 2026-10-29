package com.example.salaryadvance.advance;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.salaryadvance.advance.dto.CreateAdvanceRequest;
import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.common.BusinessRuleViolationException;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.employee.EmployeeRepository;
import com.example.salaryadvance.employer.EmployerRepository;
import com.example.salaryadvance.support.TestEmployers;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/**
 * Two threads each request an amount that alone fits under the 40% limit but together exceed it.
 * With pessimistic locking, exactly one create should succeed.
 * Limitation: H2 locking differs from MySQL FOR UPDATE; this still validates serialization under the test DB.
 */
@SpringBootTest
@ActiveProfiles("test")
class AdvanceConcurrencyTest {

    @Autowired
    private AdvanceService advanceService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private EmployerRepository employerRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void onlyOneOfTwoOverLimitRequestsSucceeds() throws Exception {
        String suffix = String.valueOf(System.nanoTime());
        User user = userRepository.save(new User(
                "conc-" + suffix + "@example.com",
                passwordEncoder.encode("password123"),
                Role.EMPLOYEE,
                Instant.now()));
        employeeRepository.save(new Employee(
                user,
                TestEmployers.save(employerRepository, "Acme"),
                "CONC-" + suffix,
                "Concurrent",
                new BigDecimal("10000.00"),
                true,
                Instant.now()));

        // Limit = 4000. Each request 3000; both cannot succeed.
        CreateAdvanceRequest body = new CreateAdvanceRequest(new BigDecimal("3000.00"), "race");
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger limitRejections = new AtomicInteger();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            tasks.add(() -> {
                try {
                    advanceService.create(user.getId(), "race-key-" + idx, body);
                    successes.incrementAndGet();
                } catch (BusinessRuleViolationException ex) {
                    limitRejections.incrementAndGet();
                }
                return null;
            });
        }

        List<Future<Void>> futures = pool.invokeAll(tasks);
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        for (Future<Void> future : futures) {
            future.get(5, TimeUnit.SECONDS);
        }

        assertThat(successes.get()).isEqualTo(1);
        assertThat(limitRejections.get()).isEqualTo(1);
    }
}
