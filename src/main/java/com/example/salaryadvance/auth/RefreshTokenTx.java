package com.example.salaryadvance.auth;

import com.example.salaryadvance.config.AuthProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** All refresh-token DB work. A separate bean so RefreshTokenService can call it through the transactional proxy. */
@Component
public class RefreshTokenTx {

    private final RefreshTokenRepository repository;
    private final UserRepository userRepository;
    private final AuthProperties properties;
    private final Clock clock;

    public RefreshTokenTx(
            RefreshTokenRepository repository, UserRepository userRepository, AuthProperties properties, Clock clock) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.properties = properties;
        this.clock = clock;
    }

    /** New login session: a fresh family. Returns the raw token, which exists nowhere else. */
    @Transactional
    public String startFamily(Long userId) {
        return create(userId, UUID.randomUUID().toString(), clock.instant()).raw();
    }

    @Transactional
    public RefreshRotation rotate(String rawToken) {
        Instant now = clock.instant();
        Optional<RefreshToken> found = repository.findByTokenHashForUpdate(RefreshTokenCodec.hash(rawToken));
        if (found.isEmpty()) {
            return RefreshRotation.invalid();
        }
        RefreshToken current = found.get();
        if (current.getRevokedAt() != null) {
            // A rotated or logged-out token is being presented again: assume theft, kill the whole session.
            repository.revokeFamily(current.getFamilyId(), now);
            return RefreshRotation.reused(current.getUserId(), current.getFamilyId());
        }
        if (!current.getExpiresAt().isAfter(now)) {
            return RefreshRotation.invalid();
        }
        Optional<User> user = userRepository.findById(current.getUserId());
        if (user.isEmpty()) {
            return RefreshRotation.invalid();
        }
        Created next = create(current.getUserId(), current.getFamilyId(), now);
        current.setRevokedAt(now);
        current.setReplacedById(next.entity().getId());
        return RefreshRotation.rotated(user.get().getId(), user.get().getRole(), next.raw(), current.getFamilyId());
    }

    /** Idempotent: revokes the presented token's whole family; unknown or already-revoked tokens are a no-op. */
    @Transactional
    public void revokeFamilyOf(String rawToken) {
        repository.findByTokenHash(RefreshTokenCodec.hash(rawToken))
                .ifPresent(token -> repository.revokeFamily(token.getFamilyId(), clock.instant()));
    }

    private Created create(Long userId, String familyId, Instant now) {
        String raw = RefreshTokenCodec.newToken();
        Instant expiresAt = now.plus(Duration.ofSeconds(properties.getRefreshExpirationSeconds()));
        RefreshToken saved = repository.save(
                new RefreshToken(userId, RefreshTokenCodec.hash(raw), familyId, expiresAt, now));
        return new Created(saved, raw);
    }

    private record Created(RefreshToken entity, String raw) {
    }
}
