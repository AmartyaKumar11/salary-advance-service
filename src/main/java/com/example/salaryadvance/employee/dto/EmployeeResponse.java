package com.example.salaryadvance.employee.dto;

import com.example.salaryadvance.employee.Employee;
import java.math.BigDecimal;
import java.time.Instant;

public record EmployeeResponse(
        Long id,
        Long userId,
        Long employerId,
        String employerName,
        String employeeCode,
        String fullName,
        BigDecimal monthlySalary,
        boolean active,
        Instant createdAt) {

    public static EmployeeResponse from(Employee employee) {
        return new EmployeeResponse(
                employee.getId(),
                employee.getUser().getId(),
                employee.getEmployer().getId(),
                employee.getEmployer().getName(),
                employee.getEmployeeCode(),
                employee.getFullName(),
                employee.getMonthlySalary(),
                employee.isActive(),
                employee.getCreatedAt());
    }
}
