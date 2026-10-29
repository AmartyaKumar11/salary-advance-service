package com.example.salaryadvance.advance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

final class AdvanceFingerprint {

    private AdvanceFingerprint() {
    }

    static String of(Long employeeId, BigDecimal amount, String reason) {
        String normalizedReason = reason == null ? "" : reason.trim();
        String payload = employeeId + "|"
                + amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString() + "|"
                + normalizedReason;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }
}
