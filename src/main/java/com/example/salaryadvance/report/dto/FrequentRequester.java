package com.example.salaryadvance.report.dto;

public record FrequentRequester(
        Long employeeId, String fullName, String employerName, Long requestCount) {
}
