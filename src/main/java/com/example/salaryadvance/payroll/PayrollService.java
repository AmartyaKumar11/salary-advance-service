package com.example.salaryadvance.payroll;

import com.example.salaryadvance.advance.AdvanceRequest;
import com.example.salaryadvance.advance.AdvanceRequestRepository;
import com.example.salaryadvance.advance.AdvanceStatus;
import com.example.salaryadvance.advance.AdvanceStatusHistory;
import com.example.salaryadvance.advance.AdvanceStatusHistoryRepository;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.common.ResourceNotFoundException;
import com.example.salaryadvance.employer.Employer;
import com.example.salaryadvance.employer.EmployerRepository;
import com.example.salaryadvance.payroll.dto.PayrollRunResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PayrollService {

    private final EmployerRepository employerRepository;
    private final PayrollRunRepository payrollRunRepository;
    private final AdvanceRequestRepository advanceRequestRepository;
    private final AdvanceStatusHistoryRepository historyRepository;
    private final SystemActor systemActor;

    public PayrollService(
            EmployerRepository employerRepository,
            PayrollRunRepository payrollRunRepository,
            AdvanceRequestRepository advanceRequestRepository,
            AdvanceStatusHistoryRepository historyRepository,
            SystemActor systemActor) {
        this.employerRepository = employerRepository;
        this.payrollRunRepository = payrollRunRepository;
        this.advanceRequestRepository = advanceRequestRepository;
        this.historyRepository = historyRepository;
        this.systemActor = systemActor;
    }

    @Transactional
    public PayrollRunResponse run(Long employerId, String month) {
        Employer employer = employerRepository
                .findById(employerId)
                .orElseThrow(() -> new ResourceNotFoundException("Employer not found"));

        return payrollRunRepository
                .findByEmployerIdAndMonth(employerId, month)
                .map(existing -> PayrollRunResponse.from(existing, true))
                .orElseGet(() -> executeNewRun(employer, month));
    }

    private PayrollRunResponse executeNewRun(Employer employer, String month) {
        User system = systemActor.require();
        Instant now = Instant.now();
        List<AdvanceRequest> disbursed =
                advanceRequestRepository.findByEmployerIdAndStatus(employer.getId(), AdvanceStatus.DISBURSED);

        BigDecimal total = BigDecimal.ZERO;
        for (AdvanceRequest advance : disbursed) {
            AdvanceStatus from = advance.getStatus();
            advance.setStatus(AdvanceStatus.REPAID);
            advance.setUpdatedAt(now);
            historyRepository.save(new AdvanceStatusHistory(advance, from, AdvanceStatus.REPAID, system, now));
            total = total.add(advance.getAmount());
        }

        PayrollRun run = new PayrollRun(employer, month, disbursed.size(), total, now);
        try {
            run = payrollRunRepository.saveAndFlush(run);
        } catch (DataIntegrityViolationException ex) {
            // Concurrent first runs: return the winner's stored summary.
            PayrollRun existing = payrollRunRepository
                    .findByEmployerIdAndMonth(employer.getId(), month)
                    .orElseThrow(() -> ex);
            return PayrollRunResponse.from(existing, true);
        }
        return PayrollRunResponse.from(run, false);
    }

    @Transactional
    public void runForPayrollDay(int dayOfMonth) {
        String month = java.time.YearMonth.now(java.time.ZoneOffset.UTC).toString();
        for (Employer employer : employerRepository.findByPayrollDayAndActiveTrue(dayOfMonth)) {
            run(employer.getId(), month);
        }
    }
}
