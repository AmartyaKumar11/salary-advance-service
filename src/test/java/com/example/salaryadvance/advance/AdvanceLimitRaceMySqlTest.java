package com.example.salaryadvance.advance;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.salaryadvance.advance.dto.CreateAdvanceRequest;
import com.example.salaryadvance.common.BusinessRuleViolationException;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.support.AbstractMySqlIntegrationTest;
import com.example.salaryadvance.support.MySqlFixtures;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The stale-snapshot race: under InnoDB REPEATABLE READ, a plain read before the employee lock fixes the
 * snapshot early, so the outstanding sum misses advances committed while we waited and the limit is
 * overdrawn. H2 cannot reproduce this; see docs/study/phase-1.md for the before/after proof.
 */
class AdvanceLimitRaceMySqlTest extends AbstractMySqlIntegrationTest {

    private static final int REQUESTS = 8;

    @Autowired
    private AdvanceService advanceService;
    @Autowired
    private AdvanceRequestRepository advanceRequestRepository;
    @Autowired
    private MySqlFixtures fixtures;

    // Salary 10000.00 -> limit 4000.00. Eight concurrent 1000.00 requests with distinct keys: exactly 4 fit.
    @RepeatedTest(5)
    void concurrentCreatesWithDifferentKeysNeverOverdrawTheLimit(RepetitionInfo repetition) throws Exception {
        Employee employee = fixtures.employee(fixtures.employer(), "10000.00");
        Long userId = employee.getUser().getId();

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(REQUESTS);
        List<Future<Boolean>> outcomes = new ArrayList<>();
        try {
            for (int i = 0; i < REQUESTS; i++) {
                String key = "race-" + repetition.getCurrentRepetition() + "-" + i;
                outcomes.add(pool.submit(() -> {
                    start.await();
                    try {
                        advanceService.create(userId, key, new CreateAdvanceRequest(new BigDecimal("1000.00"), "rent"));
                        return true;
                    } catch (BusinessRuleViolationException limitExceeded) {
                        return false;
                    }
                }));
            }
            start.countDown();

            int accepted = 0;
            for (Future<Boolean> outcome : outcomes) {
                if (outcome.get(60, TimeUnit.SECONDS)) {
                    accepted++;
                }
            }
            BigDecimal outstanding = advanceRequestRepository.sumAmountByEmployeeIdAndStatusIn(
                    employee.getId(), EnumSet.of(AdvanceStatus.REQUESTED));

            assertThat(outstanding).as("outstanding after the race").isEqualByComparingTo("4000.00");
            assertThat(accepted).as("accepted requests").isEqualTo(4);
        } finally {
            pool.shutdownNow();
        }
    }
}
