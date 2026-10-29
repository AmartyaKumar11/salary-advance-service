package com.example.salaryadvance.partner;

import com.example.salaryadvance.advance.AdvanceRequest;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

@Entity
@Table(
        name = "disbursement_attempts",
        uniqueConstraints = {
            @UniqueConstraint(name = "uq_disbursement_partner_ref", columnNames = "partner_reference"),
            @UniqueConstraint(name = "uq_disbursement_advance_attempt", columnNames = {"advance_id", "attempt_no"})
        })
public class DisbursementAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "advance_id", nullable = false)
    private AdvanceRequest advance;

    @Column(name = "attempt_no", nullable = false)
    private int attemptNo;

    @Column(name = "partner_reference", nullable = false, length = 64)
    private String partnerReference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DisbursementOutcome outcome;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected DisbursementAttempt() {
    }

    public DisbursementAttempt(
            AdvanceRequest advance,
            int attemptNo,
            String partnerReference,
            DisbursementOutcome outcome,
            Instant createdAt) {
        this.advance = advance;
        this.attemptNo = attemptNo;
        this.partnerReference = partnerReference;
        this.outcome = outcome;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public AdvanceRequest getAdvance() {
        return advance;
    }

    public int getAttemptNo() {
        return attemptNo;
    }

    public String getPartnerReference() {
        return partnerReference;
    }

    public DisbursementOutcome getOutcome() {
        return outcome;
    }

    public void setOutcome(DisbursementOutcome outcome) {
        this.outcome = outcome;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
