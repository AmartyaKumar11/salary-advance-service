package com.example.salaryadvance.payroll;

import java.time.LocalDate;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "payroll.scheduler.enabled", havingValue = "true")
public class PayrollScheduler {

    private static final Logger log = LoggerFactory.getLogger(PayrollScheduler.class);

    private final PayrollService payrollService;

    public PayrollScheduler(PayrollService payrollService) {
        this.payrollService = payrollService;
    }

    @Scheduled(cron = "${payroll.scheduler.cron:0 0 6 * * *}")
    public void runDueEmployers() {
        int day = LocalDate.now(ZoneOffset.UTC).getDayOfMonth();
        if (day > 28) {
            return;
        }
        log.info("Payroll scheduler running for payroll_day={}", day);
        payrollService.runForPayrollDay(day);
    }
}
