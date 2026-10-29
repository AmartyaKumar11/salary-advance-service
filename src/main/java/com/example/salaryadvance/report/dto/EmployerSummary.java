package com.example.salaryadvance.report.dto;

import java.math.BigDecimal;

public record EmployerSummary(
        Long employerId,
        String employerName,
        Long totalRequests,
        BigDecimal totalAmount,
        Long requestedCount,
        Long approvedCount,
        Long rejectedCount,
        Long disbursementPendingCount,
        Long disbursementFailedCount,
        Long disbursedCount,
        Long repaidCount) {
}
