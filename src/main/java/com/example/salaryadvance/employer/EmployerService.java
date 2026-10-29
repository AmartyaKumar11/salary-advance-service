package com.example.salaryadvance.employer;

import com.example.salaryadvance.common.ConflictException;
import com.example.salaryadvance.common.PageRequestFactory;
import com.example.salaryadvance.common.PageResponse;
import com.example.salaryadvance.common.ResourceNotFoundException;
import com.example.salaryadvance.employer.dto.CreateEmployerRequest;
import com.example.salaryadvance.employer.dto.EmployerResponse;
import com.example.salaryadvance.employer.dto.UpdateEmployerRequest;
import java.time.Instant;
import java.util.Set;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EmployerService {

    private static final Set<String> SORT_FIELDS = Set.of("id", "name", "payrollDay", "createdAt");

    private final EmployerRepository employerRepository;
    private final PageRequestFactory pageRequestFactory;

    public EmployerService(EmployerRepository employerRepository, PageRequestFactory pageRequestFactory) {
        this.employerRepository = employerRepository;
        this.pageRequestFactory = pageRequestFactory;
    }

    @Transactional
    public EmployerResponse create(CreateEmployerRequest request) {
        String name = request.name().trim();
        if (employerRepository.existsByNameIgnoreCase(name)) {
            throw new ConflictException("Employer name already exists");
        }
        Employer employer = new Employer(name, request.payrollDay(), true, Instant.now());
        return EmployerResponse.from(employerRepository.save(employer));
    }

    @Transactional(readOnly = true)
    public PageResponse<EmployerResponse> list(Boolean active, int page, int size, String sort) {
        Pageable pageable = pageRequestFactory.create(page, size, sort, SORT_FIELDS, "id");
        return PageResponse.from(employerRepository.search(active, pageable).map(EmployerResponse::from));
    }

    @Transactional(readOnly = true)
    public EmployerResponse get(Long id) {
        return EmployerResponse.from(require(id));
    }

    @Transactional
    public EmployerResponse update(Long id, UpdateEmployerRequest request) {
        Employer employer = require(id);
        if (request.name() != null && !request.name().isBlank()) {
            String name = request.name().trim();
            employerRepository.findByNameIgnoreCase(name).ifPresent(other -> {
                if (!other.getId().equals(id)) {
                    throw new ConflictException("Employer name already exists");
                }
            });
            employer.setName(name);
        }
        if (request.payrollDay() != null) {
            employer.setPayrollDay(request.payrollDay());
        }
        if (request.active() != null) {
            employer.setActive(request.active());
        }
        return EmployerResponse.from(employer);
    }

    private Employer require(Long id) {
        return employerRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Employer not found"));
    }
}
