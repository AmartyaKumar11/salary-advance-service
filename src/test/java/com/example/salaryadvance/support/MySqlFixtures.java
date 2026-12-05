package com.example.salaryadvance.support;

import com.example.salaryadvance.advance.AdvanceRequest;
import com.example.salaryadvance.advance.AdvanceRequestRepository;
import com.example.salaryadvance.advance.AdvanceStatus;
import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.employee.EmployeeRepository;
import com.example.salaryadvance.employer.Employer;
import com.example.salaryadvance.employer.EmployerRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Test data for the shared MySQL database; every call uses unique names so test classes never collide. */
@Component
public class MySqlFixtures {

    public static final String PASSWORD = "password123";

    private final UserRepository userRepository;
    private final EmployerRepository employerRepository;
    private final EmployeeRepository employeeRepository;
    private final AdvanceRequestRepository advanceRequestRepository;
    private final PasswordEncoder passwordEncoder;

    public MySqlFixtures(
            UserRepository userRepository,
            EmployerRepository employerRepository,
            EmployeeRepository employeeRepository,
            AdvanceRequestRepository advanceRequestRepository,
            PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.employerRepository = employerRepository;
        this.employeeRepository = employeeRepository;
        this.advanceRequestRepository = advanceRequestRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    public User user(Role role) {
        return userRepository.save(new User(
                unique(role.name().toLowerCase()) + "@example.com",
                passwordEncoder.encode(PASSWORD),
                role,
                Instant.now()));
    }

    public Employer employer() {
        return employerRepository.save(new Employer(unique("Employer"), 10, true, Instant.now()));
    }

    public Employee employee(Employer employer, String monthlySalary) {
        return employeeRepository.save(new Employee(
                user(Role.EMPLOYEE),
                employer,
                unique("E"),
                "Test Employee",
                new BigDecimal(monthlySalary),
                true,
                Instant.now()));
    }

    public AdvanceRequest advance(Employee employee, String amount, AdvanceStatus status) {
        Instant now = Instant.now();
        String key = unique("seed");
        return advanceRequestRepository.save(new AdvanceRequest(
                employee, new BigDecimal(amount), status, "seed", key, "fp-" + key, now, now));
    }
}
