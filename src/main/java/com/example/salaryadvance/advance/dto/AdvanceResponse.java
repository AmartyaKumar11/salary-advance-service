package com.example.salaryadvance.advance.dto;

import com.example.salaryadvance.advance.AdvanceRequest;
import com.example.salaryadvance.advance.AdvanceStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record AdvanceResponse(
        Long id,
        Long employeeId,
        BigDecimal amount,
        AdvanceStatus status,
        String reason,
        Instant requestedAt,
        Instant updatedAt,
        List<StatusHistoryResponse> history) {

    public static AdvanceResponse from(AdvanceRequest advance, List<StatusHistoryResponse> history) {
        return new AdvanceResponse(
                advance.getId(),
                advance.getEmployee().getId(),
                advance.getAmount(),
                advance.getStatus(),
                advance.getReason(),
                advance.getRequestedAt(),
                advance.getUpdatedAt(),
                history);
    }

    public static AdvanceResponse summary(AdvanceRequest advance) {
        return from(advance, List.of());
    }
}
