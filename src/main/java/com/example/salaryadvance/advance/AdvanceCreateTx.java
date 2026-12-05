package com.example.salaryadvance.advance;

import com.example.salaryadvance.advance.dto.CreateAdvanceRequest;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.common.BusinessRuleViolationException;
import com.example.salaryadvance.common.IdempotencyKeyReuseException;
import com.example.salaryadvance.common.ResourceNotFoundException;
import com.example.salaryadvance.employee.Employee;
import com.example.salaryadvance.employee.EmployeeRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Component
public class AdvanceCreateTx {

    private static final BigDecimal LIMIT_RATIO = new BigDecimal("0.40");
    private static final BigDecimal MIN_AMOUNT = new BigDecimal("100.00");
    private static final Set<AdvanceStatus> OUTSTANDING = EnumSet.of(
            AdvanceStatus.REQUESTED,
            AdvanceStatus.APPROVED,
            AdvanceStatus.DISBURSEMENT_PENDING,
            AdvanceStatus.DISBURSED);

    private final EmployeeRepository employeeRepository;
    private final AdvanceRequestRepository advanceRequestRepository;
    private final AdvanceStatusHistoryRepository historyRepository;
    private final UserRepository userRepository;

    public AdvanceCreateTx(
            EmployeeRepository employeeRepository,
            AdvanceRequestRepository advanceRequestRepository,
            AdvanceStatusHistoryRepository historyRepository,
            UserRepository userRepository) {
        this.employeeRepository = employeeRepository;
        this.advanceRequestRepository = advanceRequestRepository;
        this.historyRepository = historyRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public AdvanceCreateResult create(Long userId, String idempotencyKey, CreateAdvanceRequest request) {
        // Locking read must be the first statement: under MySQL REPEATABLE READ the snapshot is taken at the
        // first plain read, so a plain read before the lock would make the outstanding sum miss rows
        // committed by the transaction we waited on. This serializes creates per employee.
        Employee employee = employeeRepository
                .findByUserIdForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee profile not found"));

        if (!employee.isActive()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Inactive employees cannot request advances");
        }

        BigDecimal amount = request.amount().setScale(2, RoundingMode.UNNECESSARY);
        if (amount.compareTo(MIN_AMOUNT) < 0) {
            throw new BusinessRuleViolationException("Amount must be at least 100.00");
        }

        String fingerprint = AdvanceFingerprint.of(employee.getId(), amount, request.reason());
        Optional<AdvanceRequest> existing =
                advanceRequestRepository.findByEmployeeIdAndIdempotencyKey(employee.getId(), idempotencyKey);
        if (existing.isPresent()) {
            AdvanceRequest prior = existing.get();
            if (!prior.getRequestFingerprint().equals(fingerprint)) {
                throw new IdempotencyKeyReuseException(
                        "Idempotency-Key was already used with a different request payload");
            }
            return new AdvanceCreateResult(prior, true);
        }

        BigDecimal outstanding =
                advanceRequestRepository.sumAmountByEmployeeIdAndStatusIn(employee.getId(), OUTSTANDING);
        BigDecimal limit = employee.getMonthlySalary().multiply(LIMIT_RATIO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal headroom = limit.subtract(outstanding).setScale(2, RoundingMode.HALF_UP);
        if (outstanding.add(amount).compareTo(limit) > 0) {
            throw new BusinessRuleViolationException(
                    "Advance would exceed 40% of monthly salary. limit=" + limit + ", headroom=" + headroom);
        }

        Instant now = Instant.now();
        AdvanceRequest advance = new AdvanceRequest(
                employee,
                amount,
                AdvanceStatus.REQUESTED,
                request.reason() == null ? null : request.reason().trim(),
                idempotencyKey,
                fingerprint,
                now,
                now);
        advance = advanceRequestRepository.save(advance);

        User actor = userRepository
                .findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        historyRepository.save(new AdvanceStatusHistory(advance, null, AdvanceStatus.REQUESTED, actor, now));

        return new AdvanceCreateResult(advance, false);
    }
}
