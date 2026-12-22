package com.lendbridge.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "client_type", nullable = false, length = 10)
    private ClientType clientType;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Column(name = "replaced_by_id")
    private Long replacedById;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "created_ip", length = 64)
    private String createdIp;

    @Column(name = "user_agent", length = 255)
    private String userAgent;

    protected RefreshToken() {
    }

    public RefreshToken(Long userId, String tokenHash, ClientType clientType, LocalDateTime expiresAt,
                        LocalDateTime createdAt, String createdIp, String userAgent) {
        this.userId = userId;
        this.tokenHash = tokenHash;
        this.clientType = clientType;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
        this.createdIp = createdIp;
        this.userAgent = userAgent;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getTokenHash() { return tokenHash; }
    public ClientType getClientType() { return clientType; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public LocalDateTime getRevokedAt() { return revokedAt; }
    public Long getReplacedById() { return replacedById; }

    public void revoke(LocalDateTime when, Long replacedById) {
        if (this.revokedAt == null) {
            this.revokedAt = when;
            this.replacedById = replacedById;
        }
    }
}
