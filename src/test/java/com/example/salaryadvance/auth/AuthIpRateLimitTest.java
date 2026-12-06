package com.example.salaryadvance.auth;

import static com.example.salaryadvance.support.AuthApi.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.salaryadvance.support.MutableClock;
import com.example.salaryadvance.support.TestClockConfig;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

// The test profile raises the cap so unrelated tests sharing 127.0.0.1 are not throttled; here we use the real default.
@SpringBootTest(properties = "app.auth.ip-max-requests=30")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestClockConfig.class)
class AuthIpRateLimitTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private MutableClock clock;
    @Autowired
    private AuthCleanupTx cleanup;
    @Autowired
    private IpHitWindowRepository ipHitWindowRepository;

    private static String ip() {
        return "10.2." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250);
    }

    private void bad(String path, String ip) throws Exception {
        json(mockMvc, path, "{}", ip);
    }

    @Test
    void thirtyFirstAuthRequestInAMinuteIs429WithTheSameProblemShape() throws Exception {
        String ip = ip();
        for (int i = 0; i < 30; i++) {
            // An empty body is a 400: it is counted (the limiter runs before body binding) but costs no BCrypt.
            json(mockMvc, "/api/auth/login", "{}", ip).andExpect(status().isBadRequest());
        }

        json(mockMvc, "/api/auth/login", "{}", ip)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.title").value("Too many requests"))
                .andExpect(jsonPath("$.instance").value("/api/auth/login"));
    }

    @Test
    void capIsSharedAcrossAuthEndpointsAndScopedToOneIp() throws Exception {
        String ip = ip();
        for (int i = 0; i < 10; i++) {
            bad("/api/auth/login", ip);
            bad("/api/auth/refresh", ip);
            bad("/api/auth/logout", ip);
        }

        json(mockMvc, "/api/auth/refresh", "{}", ip).andExpect(status().isTooManyRequests());
        json(mockMvc, "/api/auth/register", "{}", ip).andExpect(status().isTooManyRequests());
        json(mockMvc, "/api/auth/login", "{}", ip()).andExpect(status().isBadRequest());
    }

    @Test
    void windowResetsWhenTheMinuteRollsOver() throws Exception {
        String ip = ip();
        for (int i = 0; i < 31; i++) {
            bad("/api/auth/login", ip);
        }
        json(mockMvc, "/api/auth/login", "{}", ip).andExpect(status().isTooManyRequests());

        clock.advance(Duration.ofSeconds(60));
        json(mockMvc, "/api/auth/login", "{}", ip).andExpect(status().isBadRequest());
    }

    @Test
    void cleanupRemovesOldWindowsButKeepsCurrentOnes() throws Exception {
        String ip = ip();
        bad("/api/auth/login", ip);
        clock.advance(Duration.ofSeconds(300));
        String freshIp = ip();
        bad("/api/auth/login", freshIp);

        cleanup.purge();

        assertThat(ipHitWindowRepository.findAll()).extracting(IpHitWindow::getClientIp)
                .contains(freshIp).doesNotContain(ip);
    }
}
