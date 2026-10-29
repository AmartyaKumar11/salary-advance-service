package com.example.salaryadvance.report.dto;

import java.math.BigDecimal;

public record EmployerSummary(
        String employerName,
        Long totalRequests,
        BigDecimal totalAmount,
        Long requestedCount,
        Long approvedCount,
        Long rejectedCount,
        Long disbursedCount,
        Long repaidCount) {
}
