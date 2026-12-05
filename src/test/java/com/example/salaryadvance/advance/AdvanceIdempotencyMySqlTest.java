package com.example.salaryadvance.advance;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.salaryadvance.advance.AdvanceService.AdvanceResponseCreate;
import com.example.salaryadvance.advance.dto.CreateAdvanceRequest;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.support.AbstractMySqlIntegrationTest;
import com.example.salaryadvance.support.MySqlFixtures;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class AdvanceIdempotencyMySqlTest extends AbstractMySqlIntegrationTest {

    private static final int REQUESTS = 8;

    @Autowired
    private AdvanceService advanceService;
    @Autowired
    private MySqlFixtures fixtures;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void sameKeyConcurrentCreatesMakeExactlyOneAdvanceAndReplayTheRest() throws Exception {
        Employee employee = fixtures.employee(fixtures.employer(), "10000.00");
        Long userId = employee.getUser().getId();
        String key = MySqlFixtures.unique("same-key");
        CreateAdvanceRequest body = new CreateAdvanceRequest(new BigDecimal("500.00"), "rent");

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(REQUESTS);
        List<Future<AdvanceResponseCreate>> futures = new ArrayList<>();
        List<AdvanceResponseCreate> results = new ArrayList<>();
        try {
            for (int i = 0; i < REQUESTS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return advanceService.create(userId, key, body);
                }));
            }
            start.countDown();
            for (Future<AdvanceResponseCreate> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(results).filteredOn(r -> !r.replay()).hasSize(1);
        assertThat(results).filteredOn(AdvanceResponseCreate::replay).hasSize(REQUESTS - 1);
        assertThat(results).extracting(r -> r.response().id()).containsOnly(results.get(0).response().id());

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM advance_requests WHERE employee_id = ? AND idempotency_key = ?",
                Integer.class, employee.getId(), key);
        Integer history = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM advance_status_history h JOIN advance_requests a ON a.id = h.advance_id"
                        + " WHERE a.employee_id = ? AND a.idempotency_key = ?",
                Integer.class, employee.getId(), key);
        assertThat(rows).as("advance rows for the key").isEqualTo(1);
        assertThat(history).as("history rows (creation only)").isEqualTo(1);
    }
}
