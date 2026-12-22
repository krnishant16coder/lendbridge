package com.lendbridge.recipientschedule;

import com.lendbridge.common.Times;
import com.lendbridge.finance.SchedulePaymentStatus;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * One installment of the due schedule of a Funds Disbursed record.
 * paidAmount always equals the sum of all non-reversed payment allocations referencing this row.
 */
@Entity
@Table(name = "recipient_due_schedules")
public class RecipientDueSchedule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "funds_disbursed_id", nullable = false)
    private Long fundsDisbursedId;

    @Column(name = "schedule_version", nullable = false)
    private int scheduleVersion;

    @Column(name = "installment_number", nullable = false)
    private int installmentNumber;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "opening_principal", nullable = false, precision = 19, scale = 2)
    private BigDecimal openingPrincipal;

    @Column(name = "scheduled_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal scheduledAmount;

    @Column(name = "principal_component", nullable = false, precision = 19, scale = 2)
    private BigDecimal principalComponent;

    @Column(name = "accrued_amount_component", nullable = false, precision = 19, scale = 2)
    private BigDecimal accruedAmountComponent;

    @Column(name = "closing_principal", nullable = false, precision = 19, scale = 2)
    private BigDecimal closingPrincipal;

    @Column(name = "paid_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal paidAmount;

    @Column(name = "remaining_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal remainingAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 20)
    private SchedulePaymentStatus paymentStatus;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected RecipientDueSchedule() {
    }

    public RecipientDueSchedule(Long fundsDisbursedId, int scheduleVersion, int installmentNumber, LocalDate dueDate,
                                BigDecimal openingPrincipal, BigDecimal scheduledAmount, BigDecimal principalComponent,
                                BigDecimal accruedAmountComponent, BigDecimal closingPrincipal, SchedulePaymentStatus paymentStatus) {
        this.fundsDisbursedId = fundsDisbursedId;
        this.scheduleVersion = scheduleVersion;
        this.installmentNumber = installmentNumber;
        this.dueDate = dueDate;
        this.openingPrincipal = openingPrincipal;
        this.scheduledAmount = scheduledAmount;
        this.principalComponent = principalComponent;
        this.accruedAmountComponent = accruedAmountComponent;
        this.closingPrincipal = closingPrincipal;
        this.paidAmount = BigDecimal.ZERO.setScale(2);
        this.remainingAmount = scheduledAmount;
        this.paymentStatus = paymentStatus;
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

    public void applyPayment(BigDecimal amount, LocalDate today) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Allocation amount must be positive");
        }
        if (amount.compareTo(remainingAmount) > 0) {
            throw new IllegalStateException("Allocation exceeds the remaining amount of installment " + installmentNumber);
        }
        this.paidAmount = this.paidAmount.add(amount);
        this.remainingAmount = this.scheduledAmount.subtract(this.paidAmount);
        this.paymentStatus = SchedulePaymentStatus.derive(scheduledAmount, paidAmount, dueDate, today);
    }

    public void applyReversal(BigDecimal amount, LocalDate today) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Reversal amount must be positive");
        }
        if (amount.compareTo(paidAmount) > 0) {
            throw new IllegalStateException("Reversal exceeds the paid amount of installment " + installmentNumber);
        }
        this.paidAmount = this.paidAmount.subtract(amount);
        this.remainingAmount = this.scheduledAmount.subtract(this.paidAmount);
        this.paymentStatus = SchedulePaymentStatus.derive(scheduledAmount, paidAmount, dueDate, today);
    }

    public Long getId() { return id; }
    public Long getFundsDisbursedId() { return fundsDisbursedId; }
    public int getScheduleVersion() { return scheduleVersion; }
    public int getInstallmentNumber() { return installmentNumber; }
    public LocalDate getDueDate() { return dueDate; }
    public BigDecimal getOpeningPrincipal() { return openingPrincipal; }
    public BigDecimal getScheduledAmount() { return scheduledAmount; }
    public BigDecimal getPrincipalComponent() { return principalComponent; }
    public BigDecimal getAccruedAmountComponent() { return accruedAmountComponent; }
    public BigDecimal getClosingPrincipal() { return closingPrincipal; }
    public BigDecimal getPaidAmount() { return paidAmount; }
    public BigDecimal getRemainingAmount() { return remainingAmount; }
    public SchedulePaymentStatus getPaymentStatus() { return paymentStatus; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
