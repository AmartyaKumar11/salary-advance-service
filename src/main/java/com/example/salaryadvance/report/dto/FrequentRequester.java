package com.example.salaryadvance.report.dto;

public record FrequentRequester(
        Long employeeId, String fullName, Long employerId, String employerName, Long requestCount) {
}
