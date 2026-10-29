package com.example.salaryadvance.advance;

import com.example.salaryadvance.advance.dto.AdvanceResponse;
import com.example.salaryadvance.advance.dto.CreateAdvanceRequest;
import com.example.salaryadvance.common.PageResponse;
import com.example.salaryadvance.security.UserPrincipal;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/advances")
public class AdvanceController {

    private final AdvanceService advanceService;

    public AdvanceController(AdvanceService advanceService) {
        this.advanceService = advanceService;
    }

    @PostMapping
    public ResponseEntity<AdvanceResponse> create(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateAdvanceRequest request) {
        AdvanceService.AdvanceResponseCreate result =
                advanceService.create(principal.getId(), idempotencyKey, request);
        if (result.replay()) {
            return ResponseEntity.ok()
                    .header("Idempotent-Replay", "true")
                    .body(result.response());
        }
        return ResponseEntity.created(URI.create("/api/advances/" + result.response().id()))
                .body(result.response());
    }

    @GetMapping
    public ResponseEntity<PageResponse<AdvanceResponse>> list(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) AdvanceStatus status,
            @RequestParam(required = false) Long employeeId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return ResponseEntity.ok(advanceService.list(principal, status, employeeId, page, size, sort));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AdvanceResponse> get(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable Long id) {
        return ResponseEntity.ok(advanceService.getById(id, principal));
    }
}
