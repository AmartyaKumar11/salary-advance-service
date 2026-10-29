package com.example.salaryadvance.advance;

import com.example.salaryadvance.advance.dto.AdvanceResponse;
import com.example.salaryadvance.advance.dto.UpdateAdvanceStatusRequest;
import com.example.salaryadvance.partner.DisbursementService;
import com.example.salaryadvance.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/advances")
public class AdminAdvanceController {

    private final AdvanceService advanceService;
    private final DisbursementService disbursementService;

    public AdminAdvanceController(AdvanceService advanceService, DisbursementService disbursementService) {
        this.advanceService = advanceService;
        this.disbursementService = disbursementService;
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<AdvanceResponse> updateStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody UpdateAdvanceStatusRequest request) {
        return ResponseEntity.ok(advanceService.transition(id, request.status(), principal.getId()));
    }

    @PostMapping("/{id}/reconcile")
    public ResponseEntity<AdvanceResponse> reconcile(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable Long id) {
        return ResponseEntity.ok(disbursementService.reconcile(id, principal.getId()));
    }
}
