package com.example.salaryadvance.auth;

import com.example.salaryadvance.config.AuthProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AuthCleanupTx {

    private final LoginAttemptRepository loginAttempts;
    private final IpHitWindowRepository ipHits;
    private final RefreshTokenRepository refreshTokens;
    private final AuthProperties properties;
    private final Clock clock;

    public AuthCleanupTx(
            LoginAttemptRepository loginAttempts,
            IpHitWindowRepository ipHits,
            RefreshTokenRepository refreshTokens,
            AuthProperties properties,
            Clock clock) {
        this.loginAttempts = loginAttempts;
        this.ipHits = ipHits;
        this.refreshTokens = refreshTokens;
        this.properties = properties;
        this.clock = clock;
    }

    /** Deletes rows that can no longer affect a decision. Returns the total number of rows removed. */
    @Transactional
    public int purge() {
        Instant now = clock.instant();
        int removed = loginAttempts.deleteOlderThan(now.minusSeconds(properties.getFailedLoginWindowSeconds()));
        removed += ipHits.deleteOlderThan(now.minusSeconds(2 * properties.getIpWindowSeconds()));
        // Expired tokens are kept a while (retention) so replaying a just-expired, rotated token still trips reuse detection.
        removed += refreshTokens.deleteExpiredBefore(now.minus(Duration.ofSeconds(properties.getCleanupRetentionSeconds())));
        return removed;
    }
}
