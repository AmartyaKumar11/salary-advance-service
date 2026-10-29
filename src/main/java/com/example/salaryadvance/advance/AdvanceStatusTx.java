package com.example.salaryadvance.advance;

import com.example.salaryadvance.advance.dto.AdvanceResponse;
import com.example.salaryadvance.advance.dto.StatusHistoryResponse;
import com.example.salaryadvance.auth.User;
import com.example.salaryadvance.auth.UserRepository;
import com.example.salaryadvance.common.ResourceNotFoundException;
import java.time.Instant;
import java.util.List;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AdvanceStatusTx {

    private final AdvanceRequestRepository advanceRequestRepository;
    private final AdvanceStatusHistoryRepository historyRepository;
    private final UserRepository userRepository;
    private final AdvanceStateMachine stateMachine;

    public AdvanceStatusTx(
            AdvanceRequestRepository advanceRequestRepository,
            AdvanceStatusHistoryRepository historyRepository,
            UserRepository userRepository,
            AdvanceStateMachine stateMachine) {
        this.advanceRequestRepository = advanceRequestRepository;
        this.historyRepository = historyRepository;
        this.userRepository = userRepository;
        this.stateMachine = stateMachine;
    }

    @Transactional
    public AdvanceResponse apply(Long advanceId, AdvanceStatus newStatus, Long adminUserId) {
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

        List<StatusHistoryResponse> history = historyRepository
                .findByAdvanceIdOrderByChangedAtAsc(advance.getId())
                .stream()
                .map(StatusHistoryResponse::from)
                .toList();
        return AdvanceResponse.from(advance, history);
    }
}
