package com.example.salaryadvance.auth;

import static com.example.salaryadvance.support.AuthApi.field;
import static com.example.salaryadvance.support.AuthApi.login;
import static com.example.salaryadvance.support.AuthApi.refresh;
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
 * Real InnoDB row locks: SELECT ... FOR UPDATE on the token row must let exactly one of N simultaneous
 * refreshes rotate it. H2 cannot prove this (no real lock waits, different isolation).
 */
class RefreshTokenConcurrencyMySqlTest extends AbstractMySqlIntegrationTest {

    private static final int REQUESTS = 8;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private MySqlFixtures fixtures;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    private record Outcome(int status, String body) {
    }

    @RepeatedTest(5)
    void eightConcurrentRefreshesWithOneTokenYieldExactlyOneSuccess(RepetitionInfo repetition) throws Exception {
        String ip = "10.9." + repetition.getCurrentRepetition() + ".1";
        String original = field(
                login(mockMvc, fixtures.user(com.example.salaryadvance.auth.Role.EMPLOYEE).getEmail(), MySqlFixtures.PASSWORD, ip)
                        .andExpect(status().isOk()),
                "$.refreshToken");

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(REQUESTS);
        List<Future<Outcome>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < REQUESTS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    var response = refresh(mockMvc, original, ip).andReturn().getResponse();
                    return new Outcome(response.getStatus(), response.getContentAsString());
                }));
            }
            start.countDown();

            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> future : futures) {
                outcomes.add(future.get(60, TimeUnit.SECONDS));
            }

            List<Outcome> winners = outcomes.stream().filter(o -> o.status() == 200).toList();
            assertThat(winners).as("successful refreshes").hasSize(1);
            assertThat(outcomes.stream().filter(o -> o.status() == 401).count())
                    .as("401 responses (no 409/500 from lock conflicts)").isEqualTo(REQUESTS - 1);

            // Family consistency: the original and its one successor, linked, and all revoked because the
            // losers presented an already-rotated token (reuse detection kills the whole session).
            String winnerToken = com.jayway.jsonpath.JsonPath.read(winners.get(0).body(), "$.refreshToken");
            RefreshToken originalRow = refreshTokenRepository
                    .findByTokenHash(RefreshTokenCodec.hash(original)).orElseThrow();
            List<RefreshToken> family = refreshTokenRepository.findByFamilyIdOrderByIdAsc(originalRow.getFamilyId());
            RefreshToken successor = refreshTokenRepository
                    .findByTokenHash(RefreshTokenCodec.hash(winnerToken)).orElseThrow();

            assertThat(family).as("rows in the family").hasSize(2);
            assertThat(family).allMatch(t -> t.getRevokedAt() != null);
            assertThat(originalRow.getReplacedById()).isEqualTo(successor.getId());
            assertThat(successor.getReplacedById()).isNull();
            refresh(mockMvc, winnerToken, ip).andExpect(status().isUnauthorized());
        } finally {
            pool.shutdownNow();
        }
    }
}
