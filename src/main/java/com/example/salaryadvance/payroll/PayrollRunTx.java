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
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Transaction boundaries for a payroll run; PayrollService handles the concurrent-loser path outside them. */
@Component
public class PayrollRunTx {

    private final EmployerRepository employerRepository;
    private final PayrollRunRepository payrollRunRepository;
    private final AdvanceRequestRepository advanceRequestRepository;
    private final AdvanceStatusHistoryRepository historyRepository;
    private final SystemActor systemActor;

    public PayrollRunTx(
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

    @Transactional(readOnly = true)
    public Optional<PayrollRunResponse> findExisting(Long employerId, String month) {
        return payrollRunRepository
                .findByEmployerIdAndMonth(employerId, month)
                .map(existing -> PayrollRunResponse.from(existing, true));
    }

    private PayrollRunResponse executeNewRun(Employer employer, String month) {
        User system = systemActor.require();
        Instant now = Instant.now();

        // Claim (employer, month) before touching any advance: a concurrent run blocks on this unique key
        // holding no other locks, then fails with a duplicate and rolls back having changed nothing.
        PayrollRun run = payrollRunRepository.saveAndFlush(new PayrollRun(employer, month, 0, BigDecimal.ZERO, now));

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
        run.recordSettlement(disbursed.size(), total);
        return PayrollRunResponse.from(run, false);
    }
}
