package com.example.salaryadvance.auth;

import com.example.salaryadvance.common.TooManyRequestsException;
import com.example.salaryadvance.config.AuthProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Lockout per (normalized username, client IP). Deliberately not @Transactional: every step must commit and be
 * visible to the next one (see {@link LoginAttemptTx}).
 */
@Component
public class LoginThrottle {

    private static final String LOCKED = "Too many login attempts. Try again later.";

    private final LoginAttemptTx attempts;
    private final AuthProperties properties;
    private final Clock clock;

    public LoginThrottle(LoginAttemptTx attempts, AuthProperties properties, Clock clock) {
        this.attempts = attempts;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Reserve an attempt BEFORE the password is checked. Reserve-then-recount bounds concurrent guessing:
     * of any burst, at most {@code max} requests can observe a count within the limit.
     */
    public void acquire(String username, String ip) {
        Instant now = clock.instant();
        Instant since = now.minus(window());
        List<Instant> times = attempts.attemptTimes(username, ip, since);
        if (times.size() >= max()) {
            throw locked(times, now);
        }
        attempts.reserve(username, ip, now);
        // Rows of racers that lose stay on purpose: they count, so the burst still arms the lock.
        List<Instant> recount = attempts.attemptTimes(username, ip, since);
        if (recount.size() > max()) {
            throw locked(recount, now);
        }
    }

    public void clear(String username, String ip) {
        attempts.clear(username, ip);
    }

    // The lock lifts when the (size - max + 1)-th oldest attempt leaves the window.
    private TooManyRequestsException locked(List<Instant> times, Instant now) {
        int idx = Math.max(0, times.size() - max());
        Instant unlock = times.get(idx).plus(window());
        long seconds = Math.max(1, (Duration.between(now, unlock).toMillis() + 999) / 1000);
        return new TooManyRequestsException(LOCKED, seconds);
    }

    private int max() {
        return properties.getMaxFailedLogins();
    }

    private Duration window() {
        return Duration.ofSeconds(properties.getFailedLoginWindowSeconds());
    }
}
