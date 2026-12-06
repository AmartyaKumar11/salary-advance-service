package com.example.salaryadvance.auth;

/** Result of a rotation attempt, returned (not thrown) so a reuse-detection revoke is committed, not rolled back. */
public record RefreshRotation(Outcome outcome, Long userId, Role role, String refreshToken, String familyId) {

    public enum Outcome { ROTATED, INVALID, REUSED }

    static RefreshRotation invalid() {
        return new RefreshRotation(Outcome.INVALID, null, null, null, null);
    }

    static RefreshRotation reused(Long userId, String familyId) {
        return new RefreshRotation(Outcome.REUSED, userId, null, null, familyId);
    }

    static RefreshRotation rotated(Long userId, Role role, String refreshToken, String familyId) {
        return new RefreshRotation(Outcome.ROTATED, userId, role, refreshToken, familyId);
    }
}
