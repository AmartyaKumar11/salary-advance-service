package com.example.salaryadvance.support;

import com.example.salaryadvance.employer.Employer;
import com.example.salaryadvance.employer.EmployerRepository;
import java.time.Instant;

public final class TestEmployers {

    private TestEmployers() {
    }

    public static Employer save(EmployerRepository repository, String name) {
        return repository
                .findByNameIgnoreCase(name)
                .orElseGet(() -> repository.save(new Employer(name, 1, true, Instant.parse("2026-01-01T00:00:00Z"))));
    }
}
