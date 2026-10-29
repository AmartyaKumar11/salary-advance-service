package com.example.salaryadvance.advance;

import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AdvanceIdempotencyLookup {

    private final AdvanceRequestRepository advanceRequestRepository;

    public AdvanceIdempotencyLookup(AdvanceRequestRepository advanceRequestRepository) {
        this.advanceRequestRepository = advanceRequestRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<AdvanceRequest> findByEmployeeAndKey(Long employeeId, String idempotencyKey) {
        return advanceRequestRepository.findByEmployeeIdAndIdempotencyKey(employeeId, idempotencyKey);
    }
}
