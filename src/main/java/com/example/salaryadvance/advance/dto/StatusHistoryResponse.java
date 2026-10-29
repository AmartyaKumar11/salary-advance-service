package com.example.salaryadvance.advance.dto;

import com.example.salaryadvance.advance.AdvanceStatus;
import com.example.salaryadvance.advance.AdvanceStatusHistory;
import java.time.Instant;

public record StatusHistoryResponse(
        Long id,
        AdvanceStatus fromStatus,
        AdvanceStatus toStatus,
        Long changedByUserId,
        Instant changedAt) {

    public static StatusHistoryResponse from(AdvanceStatusHistory history) {
        return new StatusHistoryResponse(
                history.getId(),
                history.getFromStatus(),
                history.getToStatus(),
                history.getChangedBy().getId(),
                history.getChangedAt());
    }
}
