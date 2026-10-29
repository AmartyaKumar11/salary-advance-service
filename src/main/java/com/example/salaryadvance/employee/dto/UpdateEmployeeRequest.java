package com.example.salaryadvance.employee.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record UpdateEmployeeRequest(
        @DecimalMin(value = "0.01", inclusive = true) BigDecimal monthlySalary,
        Boolean active,
        @Size(max = 120) String fullName) {
}
