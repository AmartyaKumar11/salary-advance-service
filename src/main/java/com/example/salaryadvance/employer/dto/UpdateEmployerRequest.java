package com.example.salaryadvance.employer.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record UpdateEmployerRequest(
        @Size(max = 120) String name,
        @Min(1) @Max(28) Integer payrollDay,
        Boolean active) {
}
