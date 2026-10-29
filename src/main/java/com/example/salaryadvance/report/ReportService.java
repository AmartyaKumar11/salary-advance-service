package com.example.salaryadvance.report;

import com.example.salaryadvance.advance.AdvanceRequestRepository;
import com.example.salaryadvance.report.dto.ReportSummaryResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReportService {

    private final AdvanceRequestRepository advanceRequestRepository;

    public ReportService(AdvanceRequestRepository advanceRequestRepository) {
        this.advanceRequestRepository = advanceRequestRepository;
    }

    @Transactional(readOnly = true)
    public ReportSummaryResponse summary(long minRequests) {
        if (minRequests < 1) {
            throw new IllegalArgumentException("minRequests must be >= 1");
        }
        Instant since = Instant.now().minus(30, ChronoUnit.DAYS);
        return new ReportSummaryResponse(
                advanceRequestRepository.summarizeByEmployer(),
                advanceRequestRepository.findFrequentRequesters(since, minRequests));
    }
}
