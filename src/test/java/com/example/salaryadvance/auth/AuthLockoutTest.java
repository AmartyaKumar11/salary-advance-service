package com.example.salaryadvance.auth;

import static com.example.salaryadvance.support.AuthApi.login;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.salaryadvance.support.MutableClock;
import com.example.salaryadvance.support.TestClockConfig;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestClockConfig.class)
class AuthLockoutTest {

    private static final String PASSWORD = "password123";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private LoginAttemptRepository loginAttemptRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private MutableClock clock;

    private String user() {
        String email = "lock-" + UUID.randomUUID() + "@example.com";
        userRepository.save(new User(email, passwordEncoder.encode(PASSWORD), Role.EMPLOYEE, Instant.now()));
        return email;
    }

    private static String ip() {
        return "10.1." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250);
    }

    @Test
    void fiveFailuresLockOutWith429AndRetryAfterEvenForTheCorrectPassword() throws Exception {
        String email = user();
        String ip = ip();
        for (int i = 0; i < 5; i++) {
            login(mockMvc, email, "wrong-password", ip).andExpect(status().isUnauthorized());
        }

        login(mockMvc, email, "wrong-password", ip)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.title").value("Too many requests"))
                .andExpect(header().string("Retry-After", "900"));
        // The correct password is refused too while locked: otherwise the lock would not stop guessing.
        login(mockMvc, email, PASSWORD, ip).andExpect(status().isTooManyRequests());
    }

    @Test
    void retryAfterShrinksAsTimePassesAndLoginWorksAgainAfterTheWindow() throws Exception {
        String email = user();
        String ip = ip();
        for (int i = 0; i < 5; i++) {
            login(mockMvc, email, "wrong-password", ip);
        }

        clock.advance(Duration.ofSeconds(600));
        login(mockMvc, email, PASSWORD, ip)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "300"));

        clock.advance(Duration.ofSeconds(301));
        login(mockMvc, email, PASSWORD, ip).andExpect(status().isOk());
    }

    @Test
    void successfulLoginResetsTheCounter() throws Exception {
        String email = user();
        String ip = ip();
        for (int i = 0; i < 4; i++) {
            login(mockMvc, email, "wrong-password", ip).andExpect(status().isUnauthorized());
        }
        login(mockMvc, email, PASSWORD, ip).andExpect(status().isOk());

        // 4 more failures would be attempts 5-8 without the reset; with it they are 1-4 and none is blocked.
        for (int i = 0; i < 4; i++) {
            login(mockMvc, email, "wrong-password", ip).andExpect(status().isUnauthorized());
        }
        login(mockMvc, email, "wrong-password", ip).andExpect(status().isUnauthorized());
        login(mockMvc, email, "wrong-password", ip).andExpect(status().isTooManyRequests());
    }

    @Test
    void lockoutIsPerUsernameAndIpPair() throws Exception {
        String victim = user();
        String other = user();
        String attackerIp = ip();
        for (int i = 0; i < 5; i++) {
            login(mockMvc, victim, "wrong-password", attackerIp);
        }

        login(mockMvc, victim, PASSWORD, attackerIp).andExpect(status().isTooManyRequests());
        // The real owner on another IP, and the attacker's IP against another account, are unaffected.
        login(mockMvc, victim, PASSWORD, ip()).andExpect(status().isOk());
        login(mockMvc, other, PASSWORD, attackerIp).andExpect(status().isOk());
    }

    @Test
    void usernameIsNormalizedSoCaseVariantsShareOneCounter() throws Exception {
        String email = user();
        String ip = ip();
        String[] variants = {email.toUpperCase(), email, email.toUpperCase(), email, email.toUpperCase()};
        for (String variant : variants) {
            login(mockMvc, variant, "wrong-password", ip).andExpect(status().isUnauthorized());
        }
        login(mockMvc, email, PASSWORD, ip).andExpect(status().isTooManyRequests());
    }

    @Test
    void unknownUserIsIndistinguishableFromWrongPasswordIncludingTheLockout() throws Exception {
        String known = user();
        String unknown = "missing-" + UUID.randomUUID() + "@example.com";
        String knownIp = ip();
        String unknownIp = ip();

        for (int i = 0; i < 6; i++) {
            ResultActions a = login(mockMvc, known, "wrong-password", knownIp);
            ResultActions b = login(mockMvc, unknown, "wrong-password", unknownIp);
            assertThat(b.andReturn().getResponse().getStatus()).isEqualTo(a.andReturn().getResponse().getStatus());
            assertThat(body(b)).isEqualTo(body(a));
            assertThat(b.andReturn().getResponse().getHeader("Retry-After"))
                    .isEqualTo(a.andReturn().getResponse().getHeader("Retry-After"));
        }
        // Unknown names are throttled exactly like real ones (that is what keeps them indistinguishable).
        assertThat(loginAttemptRepository.countByUsername(unknown)).isEqualTo(5);
    }

    @Test
    void unknownUserCostsComparableTimeToAWrongPassword() throws Exception {
        String known = user();
        login(mockMvc, known, "warm-up", ip());
        List<Long> knownNanos = new ArrayList<>();
        List<Long> unknownNanos = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            knownNanos.add(timeLogin(known));
            unknownNanos.add(timeLogin("missing-" + UUID.randomUUID() + "@example.com"));
        }
        long knownMedian = median(knownNanos);
        long unknownMedian = median(unknownNanos);
        // Without the dummy BCrypt check the unknown path is ~100x faster; require at least half the cost.
        assertThat(unknownMedian).as("unknown=%dus known=%dus", unknownMedian / 1000, knownMedian / 1000)
                .isGreaterThan(knownMedian / 2);
    }

    private long timeLogin(String email) throws Exception {
        long start = System.nanoTime();
        login(mockMvc, email, "wrong-password", ip()).andExpect(status().isUnauthorized());
        return System.nanoTime() - start;
    }

    private static long median(List<Long> values) {
        List<Long> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        return sorted.get(sorted.size() / 2);
    }

    // The whole body (title, detail, instance, status) must not depend on whether the account exists.
    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }
}
