package com.example.salaryadvance.advance;

import com.example.salaryadvance.common.InvalidStateTransitionException;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class AdvanceStateMachine {

    private final Map<AdvanceStatus, Set<AdvanceStatus>> allowed = new EnumMap<>(AdvanceStatus.class);

    public AdvanceStateMachine() {
        allowed.put(AdvanceStatus.REQUESTED, EnumSet.of(AdvanceStatus.APPROVED, AdvanceStatus.REJECTED));
        allowed.put(AdvanceStatus.APPROVED, EnumSet.of(AdvanceStatus.DISBURSEMENT_PENDING));
        allowed.put(
                AdvanceStatus.DISBURSEMENT_PENDING,
                EnumSet.of(AdvanceStatus.DISBURSED, AdvanceStatus.DISBURSEMENT_FAILED));
        allowed.put(AdvanceStatus.DISBURSEMENT_FAILED, EnumSet.of(AdvanceStatus.DISBURSEMENT_PENDING));
        allowed.put(AdvanceStatus.DISBURSED, EnumSet.of(AdvanceStatus.REPAID));
        allowed.put(AdvanceStatus.REJECTED, EnumSet.noneOf(AdvanceStatus.class));
        allowed.put(AdvanceStatus.REPAID, EnumSet.noneOf(AdvanceStatus.class));
    }

    public void assertTransition(AdvanceStatus from, AdvanceStatus to) {
        Set<AdvanceStatus> next = allowed.getOrDefault(from, Set.of());
        if (!next.contains(to)) {
            throw new InvalidStateTransitionException(
                    "Cannot transition from " + from + " to " + to);
        }
    }
}
