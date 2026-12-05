package com.example.salaryadvance.payroll;

import com.example.salaryadvance.employer.Employer;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(
        name = "payroll_runs",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_payroll_employer_month",
                columnNames = {"employer_id", "payroll_month"}))
public class PayrollRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employer_id", nullable = false)
    private Employer employer;

    @Column(name = "payroll_month", nullable = false, length = 7, columnDefinition = "CHAR(7)")
    private String month;

    @Column(name = "settled_count", nullable = false)
    private int settledCount;

    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PayrollRun() {
    }

    public PayrollRun(
            Employer employer, String month, int settledCount, BigDecimal totalAmount, Instant createdAt) {
        this.employer = employer;
        this.month = month;
        this.settledCount = settledCount;
        this.totalAmount = totalAmount;
        this.createdAt = createdAt;
    }

    public void recordSettlement(int settledCount, BigDecimal totalAmount) {
        this.settledCount = settledCount;
        this.totalAmount = totalAmount;
    }

    public Long getId() {
        return id;
    }

    public Employer getEmployer() {
        return employer;
    }

    public String getMonth() {
        return month;
    }

    public int getSettledCount() {
        return settledCount;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
