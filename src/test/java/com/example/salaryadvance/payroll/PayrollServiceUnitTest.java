package com.example.salaryadvance.payroll;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.salaryadvance.advance.AdvanceRequest;
import com.example.salaryadvance.advance.AdvanceRequestRepository;
import com.example.salaryadvance.advance.AdvanceStatus;
import com.example.salaryadvance.advance.AdvanceStatusHistoryRepository;
import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.employer.Employer;
import com.example.salaryadvance.employer.EmployerRepository;
import com.example.salaryadvance.payroll.dto.PayrollRunResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(MockitoExtension.class)
class PayrollServiceUnitTest {

    @Mock
    private EmployerRepository employerRepository;
    @Mock
    private PayrollRunRepository payrollRunRepository;
    @Mock
    private AdvanceRequestRepository advanceRequestRepository;
    @Mock
    private AdvanceStatusHistoryRepository historyRepository;
    @Mock
    private SystemActor systemActor;

    private PayrollService payrollService;
    private Employer employer;
    private User systemUser;

    @BeforeEach
    void setUp() {
        PayrollRunTx payrollRunTx = new PayrollRunTx(
                employerRepository,
                payrollRunRepository,
                advanceRequestRepository,
                historyRepository,
                systemActor);
        payrollService = new PayrollService(employerRepository, payrollRunTx);
        employer = new Employer("Acme", 15, true, Instant.parse("2026-01-01T00:00:00Z"));
        setId(employer, 1L);
        systemUser = new User(SystemActor.EMAIL, "hash", Role.EMPLOYEE, Instant.parse("2026-01-01T00:00:00Z"));
        setId(systemUser, 99L);
    }

    @Test
    void returnsStoredSummaryOnReplayWithoutTouchingAdvances() {
        PayrollRun existing = new PayrollRun(employer, "2026-10", 2, new BigDecimal("500.00"), Instant.now());
        setId(existing, 5L);
        when(employerRepository.findById(1L)).thenReturn(Optional.of(employer));
        when(payrollRunRepository.findByEmployerIdAndMonth(1L, "2026-10")).thenReturn(Optional.of(existing));

        PayrollRunResponse response = payrollService.run(1L, "2026-10");

        assertThat(response.replay()).isTrue();
        assertThat(response.settledCount()).isEqualTo(2);
        verify(advanceRequestRepository, never()).findByEmployerIdAndStatus(any(), any());
    }

    @Test
    void settlesDisbursedAdvancesAndWritesHistory() {
        when(employerRepository.findById(1L)).thenReturn(Optional.of(employer));
        when(payrollRunRepository.findByEmployerIdAndMonth(1L, "2026-10")).thenReturn(Optional.empty());
        when(systemActor.require()).thenReturn(systemUser);

        User empUser = new User("e@ex.com", "hash", Role.EMPLOYEE, Instant.now());
        setId(empUser, 2L);
        Employee employee = new Employee(empUser, employer, "E1", "Ada", new BigDecimal("10000"), true, Instant.now());
        setId(employee, 3L);
        AdvanceRequest advance = new AdvanceRequest(
                employee,
                new BigDecimal("250.00"),
                AdvanceStatus.DISBURSED,
                "r",
                "k",
                "fp",
                Instant.now(),
                Instant.now());
        setId(advance, 10L);
        when(advanceRequestRepository.findByEmployerIdAndStatus(1L, AdvanceStatus.DISBURSED))
                .thenReturn(List.of(advance));
        when(payrollRunRepository.saveAndFlush(any())).thenAnswer(inv -> {
            PayrollRun run = inv.getArgument(0);
            setId(run, 7L);
            return run;
        });

        PayrollRunResponse response = payrollService.run(1L, "2026-10");

        assertThat(response.replay()).isFalse();
        assertThat(response.settledCount()).isEqualTo(1);
        assertThat(response.totalAmount()).isEqualByComparingTo("250.00");
        assertThat(advance.getStatus()).isEqualTo(AdvanceStatus.REPAID);
        verify(historyRepository).save(any());
        ArgumentCaptor<PayrollRun> captor = ArgumentCaptor.forClass(PayrollRun.class);
        verify(payrollRunRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getMonth()).isEqualTo("2026-10");
        verify(advanceRequestRepository).findByEmployerIdAndStatus(eq(1L), eq(AdvanceStatus.DISBURSED));
    }

    @Test
    void duplicateRunCaughtOutsideTransactionReturnsWinnersSummary() {
        PayrollRunTx tx = mock(PayrollRunTx.class);
        PayrollRunResponse winner = new PayrollRunResponse(
                5L, 1L, "2026-10", 3, new BigDecimal("900.00"), Instant.parse("2026-10-01T00:00:00Z"), true);
        when(tx.run(1L, "2026-10")).thenThrow(new DataIntegrityViolationException("uq_payroll_employer_month"));
        when(tx.findExisting(1L, "2026-10")).thenReturn(Optional.of(winner));

        PayrollRunResponse response = new PayrollService(employerRepository, tx).run(1L, "2026-10");

        assertThat(response).isEqualTo(winner);
        assertThat(response.replay()).isTrue();
    }

    @Test
    void duplicateWithoutVisibleWinnerIsRethrown() {
        PayrollRunTx tx = mock(PayrollRunTx.class);
        DataIntegrityViolationException duplicate = new DataIntegrityViolationException("uq_payroll_employer_month");
        when(tx.run(1L, "2026-10")).thenThrow(duplicate);
        when(tx.findExisting(1L, "2026-10")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> new PayrollService(employerRepository, tx).run(1L, "2026-10"))
                .isSameAs(duplicate);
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
