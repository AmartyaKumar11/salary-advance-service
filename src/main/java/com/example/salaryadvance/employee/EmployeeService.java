package com.example.salaryadvance.employee;

import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.common.ConflictException;
import com.example.salaryadvance.common.PageRequestFactory;
import com.example.salaryadvance.common.PageResponse;
import com.example.salaryadvance.common.ResourceNotFoundException;
import com.example.salaryadvance.employee.dto.CreateEmployeeRequest;
import com.example.salaryadvance.employee.dto.EmployeeResponse;
import com.example.salaryadvance.employee.dto.UpdateEmployeeRequest;
import com.example.salaryadvance.employer.Employer;
import com.example.salaryadvance.employer.EmployerRepository;
import java.time.Instant;
import java.util.Set;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EmployeeService {

    private static final Set<String> ADMIN_SORT_FIELDS = Set.of("id", "fullName", "createdAt");

    private final EmployeeRepository employeeRepository;
    private final UserRepository userRepository;
    private final EmployerRepository employerRepository;
    private final PageRequestFactory pageRequestFactory;

    public EmployeeService(
            EmployeeRepository employeeRepository,
            UserRepository userRepository,
            EmployerRepository employerRepository,
            PageRequestFactory pageRequestFactory) {
        this.employeeRepository = employeeRepository;
        this.userRepository = userRepository;
        this.employerRepository = employerRepository;
        this.pageRequestFactory = pageRequestFactory;
    }

    @Transactional(readOnly = true)
    public EmployeeResponse getMe(Long userId) {
        Employee employee = employeeRepository
                .findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee profile not found"));
        return EmployeeResponse.from(employee);
    }

    @Transactional
    public EmployeeResponse create(CreateEmployeeRequest request) {
        User user = userRepository
                .findById(request.userId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        Employer employer = employerRepository
                .findById(request.employerId())
                .orElseThrow(() -> new ResourceNotFoundException("Employer not found"));
        if (employeeRepository.findByUserId(user.getId()).isPresent()) {
            throw new ConflictException("Employee profile already exists for this user");
        }
        Employee employee = new Employee(
                user,
                employer,
                request.employeeCode().trim(),
                request.fullName().trim(),
                request.monthlySalary(),
                true,
                Instant.now());
        return EmployeeResponse.from(employeeRepository.save(employee));
    }

    @Transactional(readOnly = true)
    public PageResponse<EmployeeResponse> list(Long employerId, Boolean active, int page, int size, String sort) {
        Pageable pageable = pageRequestFactory.create(page, size, sort, ADMIN_SORT_FIELDS, "id");
        return PageResponse.from(
                employeeRepository.search(employerId, active, pageable).map(EmployeeResponse::from));
    }

    @Transactional
    public EmployeeResponse update(Long id, UpdateEmployeeRequest request) {
        Employee employee = employeeRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found"));
        if (request.monthlySalary() != null) {
            employee.setMonthlySalary(request.monthlySalary());
        }
        if (request.active() != null) {
            employee.setActive(request.active());
        }
        if (request.fullName() != null && !request.fullName().isBlank()) {
            employee.setFullName(request.fullName().trim());
        }
        return EmployeeResponse.from(employee);
    }
}
