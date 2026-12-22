package com.lendbridge.fundsreceived;

import com.lendbridge.common.Times;
import com.lendbridge.finance.CalculationMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "funds_received")
public class FundsReceived {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "provider_user_id", nullable = false)
    private Long providerUserId;

    @Column(name = "amount_provided", nullable = false, precision = 19, scale = 2)
    private BigDecimal amountProvided;

    @Column(name = "date_received", nullable = false)
    private LocalDate dateReceived;

    @Column(name = "annual_rate", nullable = false, precision = 7, scale = 4)
    private BigDecimal annualRate;

    @Column(name = "tenure_months", nullable = false)
    private int tenureMonths;

    @Column(name = "first_due_date", nullable = false)
    private LocalDate firstDueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "calculation_method", nullable = false, length = 30)
    private CalculationMethod calculationMethod;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private FundsReceivedStatus status;

    @Column(name = "remarks", length = 500)
    private String remarks;

    @Column(name = "schedule_version", nullable = false)
    private int scheduleVersion;

    @Column(name = "posted_by")
    private Long postedBy;

    @Column(name = "posted_at")
    private LocalDateTime postedAt;

    @Column(name = "cancelled_by")
    private Long cancelledBy;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected FundsReceived() {
    }

    public FundsReceived(Long providerUserId, BigDecimal amountProvided, LocalDate dateReceived, BigDecimal annualRate,
                         int tenureMonths, LocalDate firstDueDate, CalculationMethod calculationMethod,
                         String remarks, Long createdBy) {
        this.providerUserId = providerUserId;
        this.amountProvided = amountProvided;
        this.dateReceived = dateReceived;
        this.annualRate = annualRate;
        this.tenureMonths = tenureMonths;
        this.firstDueDate = firstDueDate;
        this.calculationMethod = calculationMethod;
        this.remarks = remarks;
        this.createdBy = createdBy;
        this.status = FundsReceivedStatus.DRAFT;
        this.scheduleVersion = 1;
    }

    @PrePersist
    void prePersist() {
        LocalDateTime now = Times.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = Times.now();
    }

    public void applyDraftChanges(Long providerUserId, BigDecimal amountProvided, LocalDate dateReceived, BigDecimal annualRate,
                                  int tenureMonths, LocalDate firstDueDate, CalculationMethod calculationMethod, String remarks) {
        this.providerUserId = providerUserId;
        this.amountProvided = amountProvided;
        this.dateReceived = dateReceived;
        this.annualRate = annualRate;
        this.tenureMonths = tenureMonths;
        this.firstDueDate = firstDueDate;
        this.calculationMethod = calculationMethod;
        this.remarks = remarks;
    }

    public void markActive(Long actorId, LocalDateTime when) {
        this.status = FundsReceivedStatus.ACTIVE;
        this.postedBy = actorId;
        this.postedAt = when;
    }

    public void markCompleted() {
        this.status = FundsReceivedStatus.COMPLETED;
    }

    public void reopen() {
        this.status = FundsReceivedStatus.ACTIVE;
    }

    public void markCancelled(Long actorId, LocalDateTime when) {
        this.status = FundsReceivedStatus.CANCELLED;
        this.cancelledBy = actorId;
        this.cancelledAt = when;
    }

    public Long getId() { return id; }
    public Long getProviderUserId() { return providerUserId; }
    public BigDecimal getAmountProvided() { return amountProvided; }
    public LocalDate getDateReceived() { return dateReceived; }
    public BigDecimal getAnnualRate() { return annualRate; }
    public int getTenureMonths() { return tenureMonths; }
    public LocalDate getFirstDueDate() { return firstDueDate; }
    public CalculationMethod getCalculationMethod() { return calculationMethod; }
    public FundsReceivedStatus getStatus() { return status; }
    public String getRemarks() { return remarks; }
    public int getScheduleVersion() { return scheduleVersion; }
    public Long getPostedBy() { return postedBy; }
    public LocalDateTime getPostedAt() { return postedAt; }
    public Long getCancelledBy() { return cancelledBy; }
    public LocalDateTime getCancelledAt() { return cancelledAt; }
    public Long getCreatedBy() { return createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
