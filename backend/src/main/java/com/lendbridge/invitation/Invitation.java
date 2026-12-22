package com.lendbridge.invitation;

import com.lendbridge.common.Times;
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

import java.time.LocalDateTime;

@Entity
@Table(name = "invitations")
public class Invitation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "role_id", nullable = false)
    private Long roleId;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private InvitationStatus status;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "accepted_at")
    private LocalDateTime acceptedAt;

    @Column(name = "accepted_by_user_id")
    private Long acceptedByUserId;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Column(name = "revoked_by")
    private Long revokedBy;

    @Column(name = "invited_by", nullable = false)
    private Long invitedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected Invitation() {
    }

    public Invitation(String name, String email, Long roleId, String tokenHash, LocalDateTime expiresAt, Long invitedBy) {
        this.name = name;
        this.email = email;
        this.roleId = roleId;
        this.tokenHash = tokenHash;
        this.status = InvitationStatus.PENDING;
        this.expiresAt = expiresAt;
        this.invitedBy = invitedBy;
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

    public void markAccepted(Long userId) {
        this.status = InvitationStatus.ACCEPTED;
        this.acceptedAt = Times.now();
        this.acceptedByUserId = userId;
    }

    public void markRevoked(Long actorId) {
        this.status = InvitationStatus.REVOKED;
        this.revokedAt = Times.now();
        this.revokedBy = actorId;
    }

    public void markExpired() {
        this.status = InvitationStatus.EXPIRED;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public Long getRoleId() { return roleId; }
    public String getTokenHash() { return tokenHash; }
    public InvitationStatus getStatus() { return status; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public LocalDateTime getAcceptedAt() { return acceptedAt; }
    public Long getAcceptedByUserId() { return acceptedByUserId; }
    public LocalDateTime getRevokedAt() { return revokedAt; }
    public Long getRevokedBy() { return revokedBy; }
    public Long getInvitedBy() { return invitedBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
