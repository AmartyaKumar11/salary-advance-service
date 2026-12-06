package com.example.salaryadvance.auth;

import com.example.salaryadvance.auth.dto.TokenResponse;
import com.example.salaryadvance.security.JwtService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Orchestrates sessions. Not @Transactional: the DB work lives in {@link RefreshTokenTx}. */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    // One message for unknown, expired, revoked and reused tokens so the response is not an oracle.
    private static final String INVALID = "Invalid refresh token";

    private final RefreshTokenTx tx;
    private final JwtService jwtService;

    public RefreshTokenService(RefreshTokenTx tx, JwtService jwtService) {
        this.tx = tx;
        this.jwtService = jwtService;
    }

    public TokenResponse start(User user) {
        String refresh = tx.startFamily(user.getId());
        return response(user.getId(), user.getRole(), refresh);
    }

    public TokenResponse refresh(String rawToken) {
        RefreshRotation rotation = tx.rotate(rawToken);
        return switch (rotation.outcome()) {
            case ROTATED -> response(rotation.userId(), rotation.role(), rotation.refreshToken());
            case REUSED -> {
                log.warn("Refresh token reuse detected, family revoked: userId={}, familyId={}",
                        rotation.userId(), rotation.familyId());
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID);
            }
            case INVALID -> throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID);
        };
    }

    public void logout(String rawToken) {
        tx.revokeFamilyOf(rawToken);
    }

    private TokenResponse response(Long userId, Role role, String refreshToken) {
        return new TokenResponse(
                jwtService.issueToken(userId, role), refreshToken, "Bearer", jwtService.getExpirationSeconds());
    }
}
