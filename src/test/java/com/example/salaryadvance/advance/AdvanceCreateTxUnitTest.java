package com.example.salaryadvance.advance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.salaryadvance.advance.dto.CreateAdvanceRequest;
import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.common.BusinessRuleViolationException;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.employee.EmployeeRepository;
import com.example.salaryadvance.employer.Employer;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AdvanceCreateTxUnitTest {

    private static final Long USER_ID = 1L;
    private static final Long EMPLOYEE_ID = 10L;

    @Mock
    private EmployeeRepository employeeRepository;
    @Mock
    private AdvanceRequestRepository advanceRequestRepository;
    @Mock
    private AdvanceStatusHistoryRepository historyRepository;
    @Mock
    private UserRepository userRepository;

    private AdvanceCreateTx createTx;
    private User user;

    @BeforeEach
    void setUp() {
        createTx = new AdvanceCreateTx(employeeRepository, advanceRequestRepository, historyRepository, userRepository);
        user = new User("e@example.com", "hash", Role.EMPLOYEE, Instant.parse("2026-01-01T00:00:00Z"));
        setId(user, USER_ID);
        Employer employer = new Employer("Acme", 1, true, Instant.parse("2026-01-01T00:00:00Z"));
        Employee employee = new Employee(
                user, employer, "E1", "Ada", new BigDecimal("10000.00"), true, Instant.parse("2026-01-01T00:00:00Z"));
        setId(employee, EMPLOYEE_ID);
        when(employeeRepository.findByUserIdForUpdate(USER_ID)).thenReturn(Optional.of(employee));
        lenient().when(advanceRequestRepository.findByEmployeeIdAndIdempotencyKey(eq(EMPLOYEE_ID), anyString()))
                .thenReturn(Optional.empty());
        lenient().when(advanceRequestRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
    }

    // Limit is 40% of 10000.00 = 4000.00; the boundary amount is allowed, one cent more is not.
    @Test
    void limitBoundaryWithOutstanding() {
        outstanding("3000.00");
        assertThat(create("1000.00").replay()).isFalse();
        assertRejected("1000.01");
    }

    @Test
    void limitBoundaryWithNothingOutstanding() {
        outstanding("0");
        assertThat(create("4000.00").replay()).isFalse();
        assertRejected("4000.01");
    }

    @Test
    void lockingReadIsTheFirstRepositoryCall() {
        outstanding("0");
        create("100.00");

        InOrder order = inOrder(employeeRepository, advanceRequestRepository);
        order.verify(employeeRepository).findByUserIdForUpdate(USER_ID);
        order.verify(advanceRequestRepository).findByEmployeeIdAndIdempotencyKey(EMPLOYEE_ID, "key-100.00");
        order.verify(advanceRequestRepository).sumAmountByEmployeeIdAndStatusIn(eq(EMPLOYEE_ID), anyCollection());
        // A plain read before the lock would fix a stale REPEATABLE READ snapshot.
        verify(employeeRepository, never()).findByUserId(any());
    }

    @Test
    void rejectedRequestWritesNothing() {
        outstanding("3500.00");
        assertRejected("600.00");
        verify(advanceRequestRepository, never()).save(any());
        verifyNoInteractions(historyRepository);
    }

    private void outstanding(String amount) {
        when(advanceRequestRepository.sumAmountByEmployeeIdAndStatusIn(eq(EMPLOYEE_ID), anyCollection()))
                .thenReturn(new BigDecimal(amount));
    }

    private AdvanceCreateResult create(String amount) {
        return createTx.create(USER_ID, "key-" + amount, new CreateAdvanceRequest(new BigDecimal(amount), "rent"));
    }

    private void assertRejected(String amount) {
        assertThatThrownBy(() -> create(amount))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("limit=4000.00");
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
