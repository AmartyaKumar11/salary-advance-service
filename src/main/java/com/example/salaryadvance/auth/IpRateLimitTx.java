package com.example.salaryadvance.auth;

import com.example.salaryadvance.config.AuthProperties;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class IpRateLimitTx {

    private final IpHitWindowRepository repository;
    private final AuthProperties properties;
    private final Clock clock;

    public IpRateLimitTx(IpHitWindowRepository repository, AuthProperties properties, Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
    }

    /** Counts this request; returns 0 if allowed, else the seconds until the window resets. Returns (never throws) so the count commits. */
    @Transactional
    public long hit(String ip) {
        Instant now = clock.instant();
        long window = properties.getIpWindowSeconds();
        Instant windowStart = Instant.ofEpochSecond(Math.floorDiv(now.getEpochSecond(), window) * window);
        // Write first, read second: the upsert holds the row lock, so the snapshot taken by the following read
        // already contains every earlier committed increment and the count is exact.
        repository.hit(ip, windowStart);
        if (repository.hitsIn(ip, windowStart) > properties.getIpMaxRequests()) {
            return Math.max(1, windowStart.getEpochSecond() + window - now.getEpochSecond());
        }
        return 0;
    }
}
