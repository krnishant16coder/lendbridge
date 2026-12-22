package com.lendbridge.recipientpayment;

import com.lendbridge.common.Times;
import com.lendbridge.payment.PaymentMethod;
import com.lendbridge.payment.PaymentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * An amount received from a Funds Recipient. Posted payments are never modified or deleted:
 * corrections happen through reversal, which preserves the original record.
 */
@Entity
@Table(name = "recipient_payments")
public class RecipientPayment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "recipient_user_id", nullable = false)
    private Long recipientUserId;

    @Column(name = "funds_disbursed_id", nullable = false)
    private Long fundsDisbursedId;

    @Column(name = "payment_date", nullable = false)
    private LocalDate paymentDate;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "reference", length = 100)
    private String reference;

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = 30)
    private PaymentMethod method;

    @Column(name = "remarks", length = 500)
    private String remarks;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PaymentStatus status;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "reversed_by")
    private Long reversedBy;

    @Column(name = "reversed_at")
    private LocalDateTime reversedAt;

    @Column(name = "reversal_reason", length = 500)
    private String reversalReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected RecipientPayment() {
    }

    public RecipientPayment(Long recipientUserId, Long fundsDisbursedId, LocalDate paymentDate, BigDecimal amount,
                            String reference, PaymentMethod method, String remarks, Long createdBy, LocalDateTime createdAt) {
        this.recipientUserId = recipientUserId;
        this.fundsDisbursedId = fundsDisbursedId;
        this.paymentDate = paymentDate;
        this.amount = amount;
        this.reference = reference;
        this.method = method;
        this.remarks = remarks;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.status = PaymentStatus.POSTED;
    }

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = Times.now();
    }

    public void markReversed(Long actorId, String reason, LocalDateTime when) {
        this.status = PaymentStatus.REVERSED;
        this.reversedBy = actorId;
        this.reversedAt = when;
        this.reversalReason = reason;
    }

    public Long getId() { return id; }
    public Long getRecipientUserId() { return recipientUserId; }
    public Long getFundsDisbursedId() { return fundsDisbursedId; }
    public LocalDate getPaymentDate() { return paymentDate; }
    public BigDecimal getAmount() { return amount; }
    public String getReference() { return reference; }
    public PaymentMethod getMethod() { return method; }
    public String getRemarks() { return remarks; }
    public PaymentStatus getStatus() { return status; }
    public Long getCreatedBy() { return createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public Long getReversedBy() { return reversedBy; }
    public LocalDateTime getReversedAt() { return reversedAt; }
    public String getReversalReason() { return reversalReason; }
}
