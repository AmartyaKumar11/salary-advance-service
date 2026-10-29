package com.example.salaryadvance.report.dto;

import java.util.List;

public record ReportSummaryResponse(
        List<EmployerSummary> employers, List<FrequentRequester> frequentRequesters) {
}
