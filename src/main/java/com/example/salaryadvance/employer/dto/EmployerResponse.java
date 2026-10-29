package com.example.salaryadvance.employer.dto;

import com.example.salaryadvance.employer.Employer;
import java.time.Instant;

public record EmployerResponse(
        Long id, String name, int payrollDay, boolean active, Instant createdAt) {

    public static EmployerResponse from(Employer employer) {
        return new EmployerResponse(
                employer.getId(),
                employer.getName(),
                employer.getPayrollDay(),
                employer.isActive(),
                employer.getCreatedAt());
    }
}
