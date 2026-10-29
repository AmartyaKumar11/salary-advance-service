package com.example.salaryadvance.employee.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record CreateEmployeeRequest(
        @NotNull Long userId,
        @NotBlank @Size(max = 120) String employerName,
        @NotBlank @Size(max = 40) String employeeCode,
        @NotBlank @Size(max = 120) String fullName,
        @NotNull @DecimalMin(value = "0.01", inclusive = true) BigDecimal monthlySalary) {
}
