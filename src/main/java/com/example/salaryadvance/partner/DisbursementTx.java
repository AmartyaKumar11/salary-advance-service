package com.example.salaryadvance.partner;

import com.example.salaryadvance.advance.AdvanceRequest;
import com.example.salaryadvance.advance.AdvanceRequestRepository;
import com.example.salaryadvance.advance.AdvanceStateMachine;
import com.example.salaryadvance.advance.AdvanceStatus;
import com.example.salaryadvance.advance.AdvanceStatusHistory;
import com.example.salaryadvance.advance.AdvanceStatusHistoryRepository;
import com.example.salaryadvance.advance.dto.AdvanceResponse;
import com.example.salaryadvance.advance.dto.StatusHistoryResponse;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.common.InvalidStateTransitionException;
import com.example.salaryadvance.common.ResourceNotFoundException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DisbursementTx {

    private final AdvanceRequestRepository advanceRequestRepository;
    private final AdvanceStatusHistoryRepository historyRepository;
    private final DisbursementAttemptRepository attemptRepository;
    private final UserRepository userRepository;
    private final AdvanceStateMachine stateMachine;

    public DisbursementTx(
            AdvanceRequestRepository advanceRequestRepository,
            AdvanceStatusHistoryRepository historyRepository,
            DisbursementAttemptRepository attemptRepository,
            UserRepository userRepository,
            AdvanceStateMachine stateMachine) {
        this.advanceRequestRepository = advanceRequestRepository;
        this.historyRepository = historyRepository;
        this.attemptRepository = attemptRepository;
        this.userRepository = userRepository;
        this.stateMachine = stateMachine;
    }

    @Transactional
    public PendingStart markPending(Long advanceId, Long adminUserId) {
        AdvanceRequest advance = advanceRequestRepository
                .findByIdWithEmployee(advanceId)
                .orElseThrow(() -> new ResourceNotFoundException("Advance not found"));
        stateMachine.assertTransition(advance.getStatus(), AdvanceStatus.DISBURSEMENT_PENDING);

        long priorAttempts = attemptRepository.countByAdvanceId(advanceId);
        if (priorAttempts >= DisbursementService.MAX_ATTEMPTS) {
            throw new InvalidStateTransitionException(
                    "Maximum disbursement attempts (" + DisbursementService.MAX_ATTEMPTS + ") exceeded");
        }

        User admin = userRepository
                .findById(adminUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Admin user not found"));

        Instant now = Instant.now();
        AdvanceStatus from = advance.getStatus();
        advance.setStatus(AdvanceStatus.DISBURSEMENT_PENDING);
        advance.setUpdatedAt(now);
        advanceRequestRepository.saveAndFlush(advance);
        historyRepository.save(new AdvanceStatusHistory(advance, from, AdvanceStatus.DISBURSEMENT_PENDING, admin, now));

        int attemptNo = (int) priorAttempts + 1;
        String reference = advanceId + "-" + attemptNo;
        DisbursementAttempt attempt = attemptRepository.saveAndFlush(new DisbursementAttempt(
                advance, attemptNo, reference, DisbursementOutcome.PENDING, now));

        return new PendingStart(advanceId, attempt.getId(), reference, advance.getAmount());
    }

    @Transactional
    public AdvanceResponse applyPartnerResult(
            Long advanceId,
            Long attemptId,
            String partnerReference,
            PartnerOutcome outcome,
            Long adminUserId) {
        AdvanceRequest advance = advanceRequestRepository
                .findByIdWithEmployee(advanceId)
                .orElseThrow(() -> new ResourceNotFoundException("Advance not found"));
        DisbursementAttempt attempt = attemptRepository
                .findById(attemptId)
                .orElseThrow(() -> new ResourceNotFoundException("Disbursement attempt not found"));
        User admin = userRepository
                .findById(adminUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Admin user not found"));

        Instant now = Instant.now();
        if (outcome == PartnerOutcome.TIMEOUT) {
            attempt.setOutcome(DisbursementOutcome.TIMEOUT);
            // Leave advance in DISBURSEMENT_PENDING for reconcile.
            return toResponse(advance);
        }

        AdvanceStatus target = outcome == PartnerOutcome.SUCCESS
                ? AdvanceStatus.DISBURSED
                : AdvanceStatus.DISBURSEMENT_FAILED;
        stateMachine.assertTransition(advance.getStatus(), target);
        AdvanceStatus from = advance.getStatus();
        advance.setStatus(target);
        advance.setUpdatedAt(now);
        advanceRequestRepository.saveAndFlush(advance);
        historyRepository.save(new AdvanceStatusHistory(advance, from, target, admin, now));
        attempt.setOutcome(
                outcome == PartnerOutcome.SUCCESS ? DisbursementOutcome.SUCCESS : DisbursementOutcome.FAILURE);
        return toResponse(advance);
    }

    private AdvanceResponse toResponse(AdvanceRequest advance) {
        List<StatusHistoryResponse> history = historyRepository
                .findByAdvanceIdOrderByChangedAtAsc(advance.getId())
                .stream()
                .map(StatusHistoryResponse::from)
                .toList();
        return AdvanceResponse.from(advance, history);
    }

    public record PendingStart(Long advanceId, Long attemptId, String partnerReference, BigDecimal amount) {
    }
}
