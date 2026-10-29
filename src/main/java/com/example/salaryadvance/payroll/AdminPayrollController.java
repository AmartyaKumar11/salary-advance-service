package com.example.salaryadvance.payroll;

import com.example.salaryadvance.payroll.dto.PayrollRunRequest;
import com.example.salaryadvance.payroll.dto.PayrollRunResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/payroll-runs")
public class AdminPayrollController {

    private final PayrollService payrollService;

    public AdminPayrollController(PayrollService payrollService) {
        this.payrollService = payrollService;
    }

    @PostMapping("/{employerId}")
    public ResponseEntity<PayrollRunResponse> run(
            @PathVariable Long employerId, @Valid @RequestBody PayrollRunRequest request) {
        PayrollRunResponse response = payrollService.run(employerId, request.month());
        if (response.replay()) {
            return ResponseEntity.ok(response);
        }
        return ResponseEntity.ok(response);
    }
}
