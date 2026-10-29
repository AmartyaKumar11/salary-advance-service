package com.example.salaryadvance.partner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.example.salaryadvance.advance.AdvanceRequest;
import com.example.salaryadvance.advance.AdvanceRequestRepository;
import com.example.salaryadvance.advance.AdvanceStatus;
import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.common.InvalidStateTransitionException;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.employee.EmployeeRepository;
import com.example.salaryadvance.employer.EmployerRepository;
import com.example.salaryadvance.support.TestEmployers;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ActiveProfiles("test")
class DisbursementFlowTest {

    @Autowired
    private DisbursementService disbursementService;
    @Autowired
    private AdvanceRequestRepository advanceRequestRepository;
    @Autowired
    private DisbursementAttemptRepository attemptRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private EmployerRepository employerRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private PartnerClient partnerClient;

    private User admin;
    private AdvanceRequest advance;

    @BeforeEach
    void setUp() {
        String suffix = String.valueOf(System.nanoTime());
        admin = userRepository.save(new User(
                "admin-d-" + suffix + "@ex.com",
                passwordEncoder.encode("password123"),
                Role.ADMIN,
                Instant.now()));
        User empUser = userRepository.save(new User(
                "emp-d-" + suffix + "@ex.com",
                passwordEncoder.encode("password123"),
                Role.EMPLOYEE,
                Instant.now()));
        Employee employee = employeeRepository.save(new Employee(
                empUser,
                TestEmployers.save(employerRepository, "Disb-" + suffix),
                "D1",
                "Ada",
                new BigDecimal("10000.00"),
                true,
                Instant.now()));
        Instant now = Instant.now();
        advance = advanceRequestRepository.save(new AdvanceRequest(
                employee,
                new BigDecimal("500.00"),
                AdvanceStatus.APPROVED,
                "rent",
                "k-" + suffix,
                "fp-" + suffix,
                now,
                now));
    }

    @Test
    void successPath() {
        when(partnerClient.disburse(eq(advance.getId() + "-1"), any())).thenReturn(PartnerOutcome.SUCCESS);

        var response = disbursementService.start(advance.getId(), admin.getId());

        assertThat(response.status()).isEqualTo(AdvanceStatus.DISBURSED);
        assertThat(attemptRepository.findLatest(advance.getId()).orElseThrow().getOutcome())
                .isEqualTo(DisbursementOutcome.SUCCESS);
    }

    @Test
    void failureThenRetryThenSuccess() {
        when(partnerClient.disburse(eq(advance.getId() + "-1"), any())).thenReturn(PartnerOutcome.FAILURE);
        when(partnerClient.disburse(eq(advance.getId() + "-2"), any())).thenReturn(PartnerOutcome.SUCCESS);

        assertThat(disbursementService.start(advance.getId(), admin.getId()).status())
                .isEqualTo(AdvanceStatus.DISBURSEMENT_FAILED);
        assertThat(disbursementService.start(advance.getId(), admin.getId()).status())
                .isEqualTo(AdvanceStatus.DISBURSED);
        assertThat(attemptRepository.countByAdvanceId(advance.getId())).isEqualTo(2);
    }

    @Test
    void timeoutThenReconcile() {
        when(partnerClient.disburse(eq(advance.getId() + "-1"), any())).thenReturn(PartnerOutcome.TIMEOUT);
        when(partnerClient.lookup(eq(advance.getId() + "-1"))).thenReturn(PartnerOutcome.SUCCESS);

        assertThat(disbursementService.start(advance.getId(), admin.getId()).status())
                .isEqualTo(AdvanceStatus.DISBURSEMENT_PENDING);
        assertThat(attemptRepository.findLatest(advance.getId()).orElseThrow().getOutcome())
                .isEqualTo(DisbursementOutcome.TIMEOUT);

        assertThat(disbursementService.reconcile(advance.getId(), admin.getId()).status())
                .isEqualTo(AdvanceStatus.DISBURSED);
    }

    @Test
    void maxAttemptsExceededReturnsConflict() {
        when(partnerClient.disburse(anyString(), any())).thenReturn(PartnerOutcome.FAILURE);

        disbursementService.start(advance.getId(), admin.getId());
        disbursementService.start(advance.getId(), admin.getId());
        disbursementService.start(advance.getId(), admin.getId());

        assertThatThrownBy(() -> disbursementService.start(advance.getId(), admin.getId()))
                .isInstanceOf(InvalidStateTransitionException.class)
                .hasMessageContaining("Maximum disbursement attempts");
    }

    @Test
    void repeatedPartnerCallWithSameReferenceIsIdempotent() {
        SimulatedPartnerClient simulated = new SimulatedPartnerClient(props(0, 0, 99));
        PartnerOutcome first = simulated.disburse("ref-1", new BigDecimal("10.00"));
        PartnerOutcome second = simulated.disburse("ref-1", new BigDecimal("10.00"));
        assertThat(first).isEqualTo(PartnerOutcome.SUCCESS);
        assertThat(second).isEqualTo(first);
        assertThat(simulated.lookup("ref-1")).isEqualTo(first);
    }

    @Test
    void lookupAfterTimeoutSettlesToFinalOutcome() {
        SimulatedPartnerClient simulated = new SimulatedPartnerClient(props(0, 1.0, 1));
        assertThat(simulated.disburse("ref-t", new BigDecimal("10.00"))).isEqualTo(PartnerOutcome.TIMEOUT);
        assertThat(simulated.lookup("ref-t")).isEqualTo(PartnerOutcome.SUCCESS);
        assertThat(simulated.lookup("ref-t")).isEqualTo(PartnerOutcome.SUCCESS);
    }

    private static PartnerProperties props(double failure, double timeout, long seed) {
        PartnerProperties properties = new PartnerProperties();
        properties.setFailureRate(failure);
        properties.setTimeoutRate(timeout);
        properties.setSeed(seed);
        return properties;
    }
}
