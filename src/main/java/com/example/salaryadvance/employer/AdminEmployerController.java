package com.example.salaryadvance.employer;

import com.example.salaryadvance.common.PageResponse;
import com.example.salaryadvance.employer.dto.CreateEmployerRequest;
import com.example.salaryadvance.employer.dto.EmployerResponse;
import com.example.salaryadvance.employer.dto.UpdateEmployerRequest;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/employers")
public class AdminEmployerController {

    private final EmployerService employerService;

    public AdminEmployerController(EmployerService employerService) {
        this.employerService = employerService;
    }

    @PostMapping
    public ResponseEntity<EmployerResponse> create(@Valid @RequestBody CreateEmployerRequest request) {
        EmployerResponse created = employerService.create(request);
        return ResponseEntity.created(URI.create("/api/admin/employers/" + created.id())).body(created);
    }

    @GetMapping
    public ResponseEntity<PageResponse<EmployerResponse>> list(
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return ResponseEntity.ok(employerService.list(active, page, size, sort));
    }

    @GetMapping("/{id}")
    public ResponseEntity<EmployerResponse> get(@PathVariable Long id) {
        return ResponseEntity.ok(employerService.get(id));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<EmployerResponse> update(
            @PathVariable Long id, @Valid @RequestBody UpdateEmployerRequest request) {
        return ResponseEntity.ok(employerService.update(id, request));
    }
}
