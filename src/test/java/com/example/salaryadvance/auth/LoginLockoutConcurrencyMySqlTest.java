package com.example.salaryadvance.auth;

import static com.example.salaryadvance.support.AuthApi.login;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.salaryadvance.support.AbstractMySqlIntegrationTest;
import com.example.salaryadvance.support.MySqlFixtures;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Parallel password guessing against one (username, IP) must not get more than 5 password checks: the attempt is
 * reserved and re-counted in a new transaction before BCrypt runs. A check-then-act limiter would let all 20 through.
 */
class LoginLockoutConcurrencyMySqlTest extends AbstractMySqlIntegrationTest {

    private static final int REQUESTS = 20;
    private static final int MAX_FAILURES = 5;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private MySqlFixtures fixtures;

    @RepeatedTest(5)
    void parallelWrongGuessesNeverGetMoreThanFivePasswordChecks(RepetitionInfo repetition) throws Exception {
        String email = fixtures.user(Role.EMPLOYEE).getEmail();
        String ip = "10.8." + repetition.getCurrentRepetition() + ".1";

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(REQUESTS);
        List<Future<Integer>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < REQUESTS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return login(mockMvc, email, "wrong-password", ip).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();

            java.util.Map<Integer, Long> byStatus = new java.util.TreeMap<>();
            for (Future<Integer> future : futures) {
                byStatus.merge(future.get(120, TimeUnit.SECONDS), 1L, Long::sum);
            }
            long unauthorized = byStatus.getOrDefault(401, 0L);

            // A 401 means BCrypt ran. Every response is 401 or 429; at most 5 may be 401.
            assertThat(byStatus.keySet()).as("status distribution %s", byStatus).isSubsetOf(401, 429);
            assertThat(unauthorized).as("password checks that ran, distribution %s", byStatus)
                    .isLessThanOrEqualTo(MAX_FAILURES);
            // And the pair is locked afterwards, even for the correct password.
            login(mockMvc, email, MySqlFixtures.PASSWORD, ip).andExpect(status().isTooManyRequests());
        } finally {
            pool.shutdownNow();
        }
    }
}
