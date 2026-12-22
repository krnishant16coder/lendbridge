package com.lendbridge.providerpayment;

import com.lendbridge.common.Times;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "provider_payment_allocations")
public class ProviderPaymentAllocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_id", nullable = false)
    private Long paymentId;

    @Column(name = "schedule_id", nullable = false)
    private Long scheduleId;

    @Column(name = "installment_number", nullable = false)
    private int installmentNumber;

    @Column(name = "amount_allocated", nullable = false, precision = 19, scale = 2)
    private BigDecimal amountAllocated;

    @Column(name = "reversed", nullable = false)
    private boolean reversed;

    @Column(name = "reversed_at")
    private LocalDateTime reversedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected ProviderPaymentAllocation() {
    }

    public ProviderPaymentAllocation(Long paymentId, Long scheduleId, int installmentNumber, BigDecimal amountAllocated, LocalDateTime createdAt) {
        this.paymentId = paymentId;
        this.scheduleId = scheduleId;
        this.installmentNumber = installmentNumber;
        this.amountAllocated = amountAllocated;
        this.createdAt = createdAt;
        this.reversed = false;
    }

    public void markReversed(LocalDateTime when) {
        this.reversed = true;
        this.reversedAt = when;
    }

    public Long getId() { return id; }
    public Long getPaymentId() { return paymentId; }
    public Long getScheduleId() { return scheduleId; }
    public int getInstallmentNumber() { return installmentNumber; }
    public BigDecimal getAmountAllocated() { return amountAllocated; }
    public boolean isReversed() { return reversed; }
    public LocalDateTime getReversedAt() { return reversedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
