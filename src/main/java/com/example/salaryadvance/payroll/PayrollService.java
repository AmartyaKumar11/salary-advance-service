package com.example.salaryadvance.payroll;

import com.example.salaryadvance.employer.Employer;
import com.example.salaryadvance.employer.EmployerRepository;
import com.example.salaryadvance.payroll.dto.PayrollRunResponse;
import java.time.YearMonth;
import java.time.ZoneOffset;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/** Not transactional on purpose: the duplicate-run catch must sit outside the transaction that failed. */
@Service
public class PayrollService {

    private final EmployerRepository employerRepository;
    private final PayrollRunTx payrollRunTx;

    public PayrollService(EmployerRepository employerRepository, PayrollRunTx payrollRunTx) {
        this.employerRepository = employerRepository;
        this.payrollRunTx = payrollRunTx;
    }

    public PayrollRunResponse run(Long employerId, String month) {
        try {
            return payrollRunTx.run(employerId, month);
        } catch (DataIntegrityViolationException ex) {
            // Lost the race on UNIQUE(employer_id, payroll_month); our transaction rolled back whole.
            // The duplicate is only reported once the winner has committed, so a fresh read sees its row.
            return payrollRunTx.findExisting(employerId, month).orElseThrow(() -> ex);
        }
    }

    /** Each employer settles in its own transaction, so one failure does not roll back the others. */
    public void runForPayrollDay(int dayOfMonth) {
        String month = YearMonth.now(ZoneOffset.UTC).toString();
        for (Employer employer : employerRepository.findByPayrollDayAndActiveTrue(dayOfMonth)) {
            run(employer.getId(), month);
        }
    }
}
