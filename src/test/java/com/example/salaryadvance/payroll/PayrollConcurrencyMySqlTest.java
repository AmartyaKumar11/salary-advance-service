package com.example.salaryadvance.payroll;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.salaryadvance.advance.AdvanceRequest;
import com.example.salaryadvance.advance.AdvanceStatus;
import com.example.salaryadvance.employer.Employer;
import com.example.salaryadvance.payroll.dto.PayrollRunResponse;
import com.example.salaryadvance.support.AbstractMySqlIntegrationTest;
import com.example.salaryadvance.support.MySqlFixtures;
import com.example.salaryadvance.support.MySqlLocks;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class PayrollConcurrencyMySqlTest extends AbstractMySqlIntegrationTest {

    private static final int RUNS = 6;

    @Autowired
    private PayrollService payrollService;
    @Autowired
    private MySqlFixtures fixtures;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private DataSource dataSource;

    @Test
    void concurrentFirstRunsSettleOnceAndAllReturnTheSameRun() throws Exception {
        Employer employer = fixtures.employer();
        AdvanceRequest a = fixtures.advance(fixtures.employee(employer, "10000.00"), "200.00", AdvanceStatus.DISBURSED);
        AdvanceRequest b = fixtures.advance(fixtures.employee(employer, "10000.00"), "300.00", AdvanceStatus.DISBURSED);
        String month = "2026-11";

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(RUNS);
        List<Future<PayrollRunResponse>> futures = new ArrayList<>();
        List<PayrollRunResponse> results = new ArrayList<>();
        try {
            for (int i = 0; i < RUNS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return payrollService.run(employer.getId(), month);
                }));
            }
            start.countDown();
            for (Future<PayrollRunResponse> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(results).filteredOn(r -> !r.replay()).hasSize(1);
        assertThat(results).extracting(PayrollRunResponse::id).containsOnly(results.get(0).id());
        assertThat(results).allSatisfy(r -> {
            assertThat(r.settledCount()).isEqualTo(2);
            assertThat(r.totalAmount()).isEqualByComparingTo("500.00");
        });
        assertThat(count("SELECT COUNT(*) FROM payroll_runs WHERE employer_id = ? AND payroll_month = ?",
                employer.getId(), month)).isEqualTo(1);
        for (AdvanceRequest advance : List.of(a, b)) {
            assertThat(status(advance)).isEqualTo("REPAID");
            assertThat(repaidHistoryRows(advance)).as("settled exactly once").isEqualTo(1);
        }
    }

    @Test
    void loserBlockedOnUncommittedWinnerReturnsWinnersSummaryAndChangesNothing() throws Exception {
        Employer employer = fixtures.employer();
        AdvanceRequest advance =
                fixtures.advance(fixtures.employee(employer, "10000.00"), "250.00", AdvanceStatus.DISBURSED);
        String month = "2026-12";

        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<PayrollRunResponse> loser;
        long winnerId;
        try (Connection winner = dataSource.getConnection()) {
            winner.setAutoCommit(false);
            try (PreparedStatement insert = winner.prepareStatement(
                    "INSERT INTO payroll_runs (employer_id, payroll_month, settled_count, total_amount, created_at)"
                            + " VALUES (?, ?, 9, 999.99, UTC_TIMESTAMP(6))",
                    Statement.RETURN_GENERATED_KEYS)) {
                insert.setLong(1, employer.getId());
                insert.setString(2, month);
                insert.executeUpdate();
                try (ResultSet keys = insert.getGeneratedKeys()) {
                    keys.next();
                    winnerId = keys.getLong(1);
                }
            }
            loser = pool.submit(() -> payrollService.run(employer.getId(), month));
            // The service's claim insert is now waiting on the winner's uncommitted unique key.
            MySqlLocks.awaitLockWaits(1, Duration.ofSeconds(20));
            winner.commit();
        }

        PayrollRunResponse response;
        try {
            response = loser.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(response.replay()).isTrue();
        assertThat(response.id()).isEqualTo(winnerId);
        assertThat(response.settledCount()).isEqualTo(9);
        assertThat(response.totalAmount()).isEqualByComparingTo("999.99");
        assertThat(status(advance)).as("loser rolled back whole").isEqualTo("DISBURSED");
        assertThat(repaidHistoryRows(advance)).isZero();
    }

    private String status(AdvanceRequest advance) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM advance_requests WHERE id = ?", String.class, advance.getId());
    }

    private int repaidHistoryRows(AdvanceRequest advance) {
        return count("SELECT COUNT(*) FROM advance_status_history WHERE advance_id = ? AND to_status = 'REPAID'",
                advance.getId());
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
