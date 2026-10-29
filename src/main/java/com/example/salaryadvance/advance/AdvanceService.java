package com.example.salaryadvance.advance;

import com.example.salaryadvance.advance.dto.AdvanceResponse;
import com.example.salaryadvance.advance.dto.CreateAdvanceRequest;
import com.example.salaryadvance.advance.dto.StatusHistoryResponse;
import com.example.salaryadvance.auth.Role;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.common.PageRequestFactory;
import com.example.salaryadvance.common.PageResponse;
import com.example.salaryadvance.common.ResourceNotFoundException;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.employee.EmployeeRepository;
import com.example.salaryadvance.security.UserPrincipal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdvanceService {

    private static final BigDecimal LIMIT_RATIO = new BigDecimal("0.40");
    private static final Set<AdvanceStatus> OUTSTANDING =
            EnumSet.of(AdvanceStatus.REQUESTED, AdvanceStatus.APPROVED, AdvanceStatus.DISBURSED);
    private static final Set<String> SORT_FIELDS = Set.of("id", "amount", "requestedAt", "status");

    private final EmployeeRepository employeeRepository;
    private final AdvanceRequestRepository advanceRequestRepository;
    private final AdvanceStatusHistoryRepository historyRepository;
    private final UserRepository userRepository;
    private final AdvanceStateMachine stateMachine;
    private final AdvanceIdempotencyLookup idempotencyLookup;
    private final AdvanceCreateTx advanceCreateTx;
    private final PageRequestFactory pageRequestFactory;

    public AdvanceService(
            EmployeeRepository employeeRepository,
            AdvanceRequestRepository advanceRequestRepository,
            AdvanceStatusHistoryRepository historyRepository,
            UserRepository userRepository,
            AdvanceStateMachine stateMachine,
            AdvanceIdempotencyLookup idempotencyLookup,
            AdvanceCreateTx advanceCreateTx,
            PageRequestFactory pageRequestFactory) {
        this.employeeRepository = employeeRepository;
        this.advanceRequestRepository = advanceRequestRepository;
        this.historyRepository = historyRepository;
        this.userRepository = userRepository;
        this.stateMachine = stateMachine;
        this.idempotencyLookup = idempotencyLookup;
        this.advanceCreateTx = advanceCreateTx;
        this.pageRequestFactory = pageRequestFactory;
    }

    public AdvanceResponseCreate create(Long userId, String idempotencyKey, CreateAdvanceRequest request) {
        validateIdempotencyKey(idempotencyKey);
        try {
            AdvanceCreateResult result = advanceCreateTx.create(userId, idempotencyKey, request);
            return new AdvanceResponseCreate(toResponseWithHistory(result.advance()), result.replay());
        } catch (DataIntegrityViolationException ex) {
            // Unique key race: re-read in a new transaction and treat as replay.
            Employee employee = employeeRepository
                    .findByUserId(userId)
                    .orElseThrow(() -> new ResourceNotFoundException("Employee profile not found"));
            AdvanceRequest existing = idempotencyLookup
                    .findByEmployeeAndKey(employee.getId(), idempotencyKey)
                    .orElseThrow(() -> ex);
            return new AdvanceResponseCreate(toResponseWithHistory(existing), true);
        }
    }

    @Transactional
    public AdvanceResponse transition(Long advanceId, AdvanceStatus newStatus, Long adminUserId) {
        AdvanceRequest advance = advanceRequestRepository
                .findByIdWithEmployee(advanceId)
                .orElseThrow(() -> new ResourceNotFoundException("Advance not found"));
        stateMachine.assertTransition(advance.getStatus(), newStatus);

        User admin = userRepository
                .findById(adminUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Admin user not found"));

        AdvanceStatus from = advance.getStatus();
        Instant now = Instant.now();
        advance.setStatus(newStatus);
        advance.setUpdatedAt(now);
        try {
            advanceRequestRepository.saveAndFlush(advance);
        } catch (ObjectOptimisticLockingFailureException ex) {
            throw ex;
        }
        historyRepository.save(new AdvanceStatusHistory(advance, from, newStatus, admin, now));
        return toResponseWithHistory(advance);
    }

    @Transactional(readOnly = true)
    public PageResponse<AdvanceResponse> list(
            UserPrincipal principal, AdvanceStatus status, Long employeeId, int page, int size, String sort) {
        Pageable pageable = pageRequestFactory.create(page, size, sort, SORT_FIELDS, "requestedAt");
        if (principal.getRole() == Role.ADMIN) {
            return PageResponse.from(
                    advanceRequestRepository.searchForAdmin(status, employeeId, pageable).map(AdvanceResponse::summary));
        }
        Employee employee = employeeRepository
                .findByUserId(principal.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Employee profile not found"));
        return PageResponse.from(
                advanceRequestRepository.findByEmployeeId(employee.getId(), pageable).map(AdvanceResponse::summary));
    }

    @Transactional(readOnly = true)
    public AdvanceResponse getById(Long advanceId, UserPrincipal principal) {
        AdvanceRequest advance = advanceRequestRepository
                .findByIdWithEmployee(advanceId)
                .orElseThrow(() -> new ResourceNotFoundException("Advance not found"));
        if (principal.getRole() != Role.ADMIN) {
            Employee mine = employeeRepository
                    .findByUserId(principal.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Advance not found"));
            if (!advance.getEmployee().getId().equals(mine.getId())) {
                // Visibility: do not leak that another employee's advance exists.
                throw new ResourceNotFoundException("Advance not found");
            }
        }
        return toResponseWithHistory(advance);
    }

    boolean wouldExceedLimit(BigDecimal monthlySalary, BigDecimal outstanding, BigDecimal newAmount) {
        BigDecimal limit = monthlySalary.multiply(LIMIT_RATIO).setScale(2, RoundingMode.HALF_UP);
        return outstanding.add(newAmount).compareTo(limit) > 0;
    }

    private AdvanceResponse toResponseWithHistory(AdvanceRequest advance) {
        List<StatusHistoryResponse> history = historyRepository
                .findByAdvanceIdOrderByChangedAtAsc(advance.getId())
                .stream()
                .map(StatusHistoryResponse::from)
                .toList();
        return AdvanceResponse.from(advance, history);
    }

    private static void validateIdempotencyKey(String key) {
        if (key == null || key.isBlank() || key.length() > 64) {
            throw new IllegalArgumentException("Idempotency-Key must be 1 to 64 characters");
        }
    }

    public record AdvanceResponseCreate(AdvanceResponse response, boolean replay) {
    }
}
