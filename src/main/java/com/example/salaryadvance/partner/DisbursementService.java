package com.example.salaryadvance.partner;

import com.example.salaryadvance.advance.AdvanceRequest;
import com.example.salaryadvance.advance.AdvanceRequestRepository;
import com.example.salaryadvance.advance.AdvanceStatus;
import com.example.salaryadvance.advance.dto.AdvanceResponse;
import com.example.salaryadvance.common.InvalidStateTransitionException;
import com.example.salaryadvance.common.ResourceNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class DisbursementService {

    public static final int MAX_ATTEMPTS = 3;

    private final AdvanceRequestRepository advanceRequestRepository;
    private final DisbursementAttemptRepository attemptRepository;
    private final PartnerClient partnerClient;
    private final DisbursementTx disbursementTx;
    private final DisbursementMetrics metrics;

    public DisbursementService(
            AdvanceRequestRepository advanceRequestRepository,
            DisbursementAttemptRepository attemptRepository,
            PartnerClient partnerClient,
            DisbursementTx disbursementTx,
            DisbursementMetrics metrics) {
        this.advanceRequestRepository = advanceRequestRepository;
        this.attemptRepository = attemptRepository;
        this.partnerClient = partnerClient;
        this.disbursementTx = disbursementTx;
        this.metrics = metrics;
    }

    public AdvanceResponse start(Long advanceId, Long adminUserId) {
        DisbursementTx.PendingStart pending = disbursementTx.markPending(advanceId, adminUserId);
        // Partner call sits outside the DB transaction so a slow/hung bank call cannot hold row locks
        // or keep a connection checked out; PENDING is already committed and recoverable via reconcile.
        PartnerOutcome outcome = partnerClient.disburse(pending.partnerReference(), pending.amount());
        AdvanceResponse response = disbursementTx.applyPartnerResult(
                advanceId, pending.attemptId(), pending.partnerReference(), outcome, adminUserId);
        metrics.record(DisbursementMetrics.Stage.DISBURSE, outcome); // after the result transaction committed
        return response;
    }

    public AdvanceResponse reconcile(Long advanceId, Long adminUserId) {
        DisbursementAttempt latest = attemptRepository
                .findLatest(advanceId)
                .orElseThrow(() -> new ResourceNotFoundException("No disbursement attempt to reconcile"));
        if (latest.getOutcome() != DisbursementOutcome.TIMEOUT) {
            throw new InvalidStateTransitionException("Only TIMEOUT attempts can be reconciled");
        }
        AdvanceRequest advance = advanceRequestRepository
                .findByIdWithEmployee(advanceId)
                .orElseThrow(() -> new ResourceNotFoundException("Advance not found"));
        if (advance.getStatus() != AdvanceStatus.DISBURSEMENT_PENDING) {
            throw new InvalidStateTransitionException("Advance is not awaiting reconciliation");
        }
        PartnerOutcome outcome = partnerClient.lookup(latest.getPartnerReference());
        AdvanceResponse response = disbursementTx.applyPartnerResult(
                advanceId, latest.getId(), latest.getPartnerReference(), outcome, adminUserId);
        metrics.record(DisbursementMetrics.Stage.RECONCILE, outcome);
        return response;
    }
}
