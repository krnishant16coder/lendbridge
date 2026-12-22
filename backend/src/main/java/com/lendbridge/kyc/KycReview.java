package com.lendbridge.kyc;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "kyc_reviews")
public class KycReview {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "kyc_id", nullable = false)
    private Long kycId;

    @Column(name = "action", nullable = false, length = 20)
    private String action;

    @Column(name = "actor_user_id")
    private Long actorUserId;

    @Column(name = "reason", length = 500)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected KycReview() {
    }

    public KycReview(Long kycId, String action, Long actorUserId, String reason, LocalDateTime createdAt) {
        this.kycId = kycId;
        this.action = action;
        this.actorUserId = actorUserId;
        this.reason = reason;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public Long getKycId() { return kycId; }
    public String getAction() { return action; }
    public Long getActorUserId() { return actorUserId; }
    public String getReason() { return reason; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
