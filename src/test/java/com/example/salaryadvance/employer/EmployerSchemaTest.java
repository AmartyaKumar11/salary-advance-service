package com.example.salaryadvance.employer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.employee.EmployeeRepository;
import com.example.salaryadvance.support.TestEmployers;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

/**
 * H2 create-drop cannot run MySQL-specific V2 ALTER/UPDATE migration SQL.
 * This test asserts the post-migration entity model (employer FK + unique employer/code).
 */
@DataJpaTest
@ActiveProfiles("test")
class EmployerSchemaTest {

    @Autowired
    private EmployerRepository employerRepository;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private UserRepository userRepository;

    @Test
    void employerEmployeeFkAndUniqueCode() {
        Employer employer = TestEmployers.save(employerRepository, "SchemaCo");
        User user = userRepository.save(new User("s@ex.com", "hash", Role.EMPLOYEE, Instant.now()));
        employeeRepository.saveAndFlush(new Employee(
                user, employer, "C1", "Ada", new BigDecimal("1000.00"), true, Instant.now()));

        User other = userRepository.save(new User("t@ex.com", "hash", Role.EMPLOYEE, Instant.now()));
        assertThatThrownBy(() -> employeeRepository.saveAndFlush(new Employee(
                        other, employer, "C1", "Bob", new BigDecimal("1000.00"), true, Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(employerRepository.findById(employer.getId())).isPresent();
    }
}
