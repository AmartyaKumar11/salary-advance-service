package com.example.salaryadvance.payroll.dto;

import com.example.salaryadvance.payroll.PayrollRun;
import java.math.BigDecimal;
import java.time.Instant;

public record PayrollRunResponse(
        Long id,
        Long employerId,
        String month,
        int settledCount,
        BigDecimal totalAmount,
        Instant createdAt,
        boolean replay) {

    public static PayrollRunResponse from(PayrollRun run, boolean replay) {
        return new PayrollRunResponse(
                run.getId(),
                run.getEmployer().getId(),
                run.getMonth(),
                run.getSettledCount(),
                run.getTotalAmount(),
                run.getCreatedAt(),
                replay);
    }
}
