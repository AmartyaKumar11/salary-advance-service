package com.example.salaryadvance.advance;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.salaryadvance.common.InvalidStateTransitionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AdvanceStateMachineTest {

    private AdvanceStateMachine stateMachine;

    @BeforeEach
    void setUp() {
        stateMachine = new AdvanceStateMachine();
    }

    @ParameterizedTest
    @CsvSource({
        "REQUESTED,APPROVED",
        "REQUESTED,REJECTED",
        "APPROVED,DISBURSEMENT_PENDING",
        "DISBURSEMENT_PENDING,DISBURSED",
        "DISBURSEMENT_PENDING,DISBURSEMENT_FAILED",
        "DISBURSEMENT_FAILED,DISBURSEMENT_PENDING",
        "DISBURSED,REPAID"
    })
    void allowsLegalTransitions(AdvanceStatus from, AdvanceStatus to) {
        assertThatCode(() -> stateMachine.assertTransition(from, to)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({
        "REQUESTED,DISBURSED",
        "APPROVED,DISBURSED",
        "APPROVED,REPAID",
        "REJECTED,APPROVED",
        "REPAID,DISBURSED",
        "DISBURSED,APPROVED",
        "DISBURSEMENT_FAILED,DISBURSED"
    })
    void rejectsIllegalTransitions(AdvanceStatus from, AdvanceStatus to) {
        assertThatThrownBy(() -> stateMachine.assertTransition(from, to))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void terminalStatesHaveNoOutbound() {
        assertThatThrownBy(() -> stateMachine.assertTransition(AdvanceStatus.REJECTED, AdvanceStatus.REQUESTED))
                .isInstanceOf(InvalidStateTransitionException.class);
        assertThatThrownBy(() -> stateMachine.assertTransition(AdvanceStatus.REPAID, AdvanceStatus.REQUESTED))
                .isInstanceOf(InvalidStateTransitionException.class);
    }
}
