package com.example.salaryadvance.advance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.support.AbstractMySqlIntegrationTest;
import com.example.salaryadvance.support.MySqlFixtures;
import com.example.salaryadvance.support.MySqlLocks;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

class AdvanceStatusConflictMySqlTest extends AbstractMySqlIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private MySqlFixtures fixtures;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void concurrentStatusChangesOneWinsOtherGets409ConcurrentUpdate() throws Exception {
        AdvanceRequest advance = fixtures.advance(
                fixtures.employee(fixtures.employer(), "10000.00"), "500.00", AdvanceStatus.REQUESTED);
        String token = adminToken();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<MockHttpServletResponse>> responses;
        try (Connection holder = dataSource.getConnection()) {
            // Hold the row lock: the requests' plain reads still see version 0 (MVCC), their UPDATEs must wait.
            holder.setAutoCommit(false);
            try (PreparedStatement lock = holder.prepareStatement(
                    "SELECT id FROM advance_requests WHERE id = ? FOR UPDATE")) {
                lock.setLong(1, advance.getId());
                lock.executeQuery().close();
            }
            responses = List.of(
                    pool.submit(() -> transition(token, advance.getId(), "APPROVED")),
                    pool.submit(() -> transition(token, advance.getId(), "REJECTED")));
            List<Future<MockHttpServletResponse>> pending = responses;
            MySqlLocks.awaitLockWaits(2, Duration.ofSeconds(20), () -> pending.stream()
                    .filter(Future::isDone)
                    .findFirst()
                    .ifPresent(done -> {
                        throw new AssertionError("Request finished before blocking on the row lock: " + describe(done));
                    }));
            holder.commit();
        }

        MockHttpServletResponse first;
        MockHttpServletResponse second;
        try {
            first = responses.get(0).get(60, TimeUnit.SECONDS);
            second = responses.get(1).get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        List<MockHttpServletResponse> both = List.of(first, second);
        MockHttpServletResponse winner = both.stream().filter(r -> r.getStatus() == 200).findFirst().orElseThrow();
        MockHttpServletResponse loser = both.stream().filter(r -> r.getStatus() == 409).findFirst().orElseThrow();

        JsonNode problem = objectMapper.readTree(loser.getContentAsString());
        assertThat(problem.path("title").asText()).isEqualTo("Concurrent update");
        assertThat(loser.getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON_VALUE);

        String winningStatus = objectMapper.readTree(winner.getContentAsString()).path("status").asText();
        String stored = jdbcTemplate.queryForObject(
                "SELECT status FROM advance_requests WHERE id = ?", String.class, advance.getId());
        Long version = jdbcTemplate.queryForObject(
                "SELECT version FROM advance_requests WHERE id = ?", Long.class, advance.getId());
        Integer history = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM advance_status_history WHERE advance_id = ?", Integer.class, advance.getId());

        assertThat(stored).isEqualTo(winningStatus).isIn("APPROVED", "REJECTED");
        assertThat(version).as("exactly one update applied").isEqualTo(1L);
        assertThat(history).as("only the winner wrote history").isEqualTo(1);
    }

    private static String describe(Future<MockHttpServletResponse> done) {
        try {
            MockHttpServletResponse r = done.get();
            return r.getStatus() + " " + r.getContentAsString();
        } catch (Exception ex) {
            return ex.toString();
        }
    }

    private MockHttpServletResponse transition(String token, Long id, String status) throws Exception {
        return mockMvc.perform(patch("/api/admin/advances/{id}/status", id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"" + status + "\"}"))
                .andReturn()
                .getResponse();
    }

    private String adminToken() throws Exception {
        User admin = fixtures.user(Role.ADMIN);
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + admin.getEmail() + "\",\"password\":\"" + MySqlFixtures.PASSWORD + "\"}"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(body).path("accessToken").asText();
    }
}
