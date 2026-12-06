package com.example.salaryadvance.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.salaryadvance.config.AuthProperties;
import com.example.salaryadvance.support.MutableClock;
import com.example.salaryadvance.support.TestClockConfig;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestClockConfig.class)
class AuthCleanupTest {

    @Autowired
    private AuthCleanupTx cleanup;
    @Autowired
    private LoginAttemptTx loginAttemptTx;
    @Autowired
    private LoginAttemptRepository loginAttemptRepository;
    @Autowired
    private RefreshTokenTx refreshTokenTx;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private AuthProperties properties;
    @Autowired
    private MutableClock clock;
    @Autowired
    private ApplicationContext context;

    @Test
    void schedulerBeanIsOffByDefault() {
        assertThat(context.getBeanNamesForType(AuthCleanupScheduler.class)).isEmpty();
    }

    @Test
    void purgeRemovesOnlyRowsThatCanNoLongerMatter() {
        String stale = "stale-" + UUID.randomUUID() + "@example.com";
        String fresh = "fresh-" + UUID.randomUUID() + "@example.com";
        User user = userRepository.save(
                new User("clean-" + UUID.randomUUID() + "@example.com", passwordEncoder.encode("password123"), Role.EMPLOYEE, Instant.now()));
        loginAttemptTx.reserve(stale, "10.4.0.1", clock.instant());
        String oldToken = refreshTokenTx.startFamily(user.getId());

        clock.advance(Duration.ofSeconds(properties.getFailedLoginWindowSeconds() + 1));
        loginAttemptTx.reserve(fresh, "10.4.0.1", clock.instant());

        cleanup.purge();

        assertThat(loginAttemptRepository.countByUsername(stale)).isZero();
        assertThat(loginAttemptRepository.countByUsername(fresh)).isEqualTo(1);
        // Not yet expired, so the token survives.
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokenCodec.hash(oldToken))).isPresent();

        // Expired, but inside the retention period: kept so a replay still trips reuse detection.
        clock.advance(Duration.ofSeconds(properties.getRefreshExpirationSeconds()));
        cleanup.purge();
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokenCodec.hash(oldToken))).isPresent();

        clock.advance(Duration.ofSeconds(properties.getCleanupRetentionSeconds() + 1));
        cleanup.purge();
        assertThat(refreshTokenRepository.findByTokenHash(RefreshTokenCodec.hash(oldToken))).isEmpty();
    }
}
