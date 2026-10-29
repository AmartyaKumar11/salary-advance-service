package com.example.salaryadvance.advance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.salaryadvance.advance.dto.AdvanceResponse;
import com.example.salaryadvance.advance.dto.CreateAdvanceRequest;
import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.common.IdempotencyKeyReuseException;
import com.example.salaryadvance.common.PageRequestFactory;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.employee.EmployeeRepository;
import com.example.salaryadvance.employer.Employer;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AdvanceServiceUnitTest {

    @Mock
    private EmployeeRepository employeeRepository;
    @Mock
    private AdvanceRequestRepository advanceRequestRepository;
    @Mock
    private AdvanceStatusHistoryRepository historyRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AdvanceIdempotencyLookup idempotencyLookup;
    @Mock
    private AdvanceCreateTx advanceCreateTx;
    @Mock
    private AdvanceStatusTx advanceStatusTx;
    @Mock
    private com.example.salaryadvance.partner.DisbursementService disbursementService;

    private AdvanceService advanceService;
    private User user;
    private Employee employee;

    @BeforeEach
    void setUp() {
        advanceService = new AdvanceService(
                employeeRepository,
                advanceRequestRepository,
                historyRepository,
                userRepository,
                idempotencyLookup,
                advanceCreateTx,
                advanceStatusTx,
                new PageRequestFactory(),
                disbursementService);
        user = new User("e@example.com", "hash", Role.EMPLOYEE, Instant.parse("2026-01-01T00:00:00Z"));
        setId(user, 1L);
        Employer employer = new Employer("Acme", 1, true, Instant.parse("2026-01-01T00:00:00Z"));
        setId(employer, 7L);
        employee = new Employee(
                user, employer, "E1", "Ada", new BigDecimal("10000.00"), true, Instant.parse("2026-01-01T00:00:00Z"));
        setId(employee, 10L);
    }

    @Test
    void limitCalculation() {
        assertThat(advanceService.wouldExceedLimit(
                        new BigDecimal("10000.00"), new BigDecimal("3000.00"), new BigDecimal("1000.01")))
                .isTrue();
        assertThat(advanceService.wouldExceedLimit(
                        new BigDecimal("10000.00"), new BigDecimal("3000.00"), new BigDecimal("1000.00")))
                .isFalse();
        assertThat(advanceService.wouldExceedLimit(
                        new BigDecimal("10000.00"), BigDecimal.ZERO, new BigDecimal("4000.00")))
                .isFalse();
        assertThat(advanceService.wouldExceedLimit(
                        new BigDecimal("10000.00"), BigDecimal.ZERO, new BigDecimal("4000.01")))
                .isTrue();
    }

    @Test
    void replayReturnsSamePayload() {
        AdvanceRequest prior = new AdvanceRequest(
                employee,
                new BigDecimal("100.00"),
                AdvanceStatus.REQUESTED,
                "rent",
                "key-1",
                AdvanceFingerprint.of(10L, new BigDecimal("100.00"), "rent"),
                Instant.parse("2026-02-01T00:00:00Z"),
                Instant.parse("2026-02-01T00:00:00Z"));
        setId(prior, 99L);
        when(advanceCreateTx.create(eq(1L), eq("key-1"), any()))
                .thenReturn(new AdvanceCreateResult(prior, true));
        when(historyRepository.findByAdvanceIdOrderByChangedAtAsc(99L)).thenReturn(List.of());

        AdvanceService.AdvanceResponseCreate result =
                advanceService.create(1L, "key-1", new CreateAdvanceRequest(new BigDecimal("100.00"), "rent"));

        assertThat(result.replay()).isTrue();
        assertThat(result.response().id()).isEqualTo(99L);
    }

    @Test
    void mismatchPayloadPropagates() {
        when(advanceCreateTx.create(eq(1L), eq("key-1"), any()))
                .thenThrow(new IdempotencyKeyReuseException("reuse"));

        assertThatThrownBy(() ->
                        advanceService.create(1L, "key-1", new CreateAdvanceRequest(new BigDecimal("200.00"), "rent")))
                .isInstanceOf(IdempotencyKeyReuseException.class);
    }

    @Test
    void legalTransitionDelegatesToStatusTx() {
        when(advanceStatusTx.apply(5L, AdvanceStatus.APPROVED, 2L))
                .thenReturn(AdvanceResponse.summary(new AdvanceRequest(
                        employee,
                        new BigDecimal("100.00"),
                        AdvanceStatus.APPROVED,
                        "rent",
                        "k",
                        "fp",
                        Instant.parse("2026-02-01T00:00:00Z"),
                        Instant.parse("2026-02-01T00:00:00Z"))));

        advanceService.transition(5L, AdvanceStatus.APPROVED, 2L);

        verify(advanceStatusTx).apply(5L, AdvanceStatus.APPROVED, 2L);
    }

    @Test
    void disbursementPendingDelegatesToPartnerFlow() {
        when(disbursementService.start(5L, 2L))
                .thenReturn(AdvanceResponse.summary(new AdvanceRequest(
                        employee,
                        new BigDecimal("100.00"),
                        AdvanceStatus.DISBURSEMENT_PENDING,
                        "rent",
                        "k",
                        "fp",
                        Instant.parse("2026-02-01T00:00:00Z"),
                        Instant.parse("2026-02-01T00:00:00Z"))));

        advanceService.transition(5L, AdvanceStatus.DISBURSEMENT_PENDING, 2L);

        verify(disbursementService).start(5L, 2L);
    }

    private static void setId(Object entity, Long id) {
        try {
            var field = entity.getClass().getDeclaredField("id");
            field.setAccessible(true);
            field.set(entity, id);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
