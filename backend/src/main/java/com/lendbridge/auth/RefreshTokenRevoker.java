package com.lendbridge.auth;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Revokes refresh tokens in an independent transaction. This is required for reuse detection:
 * the surrounding refresh flow aborts with an exception, which would otherwise roll back the
 * revocation and leave the stolen token family usable.
 */
@Component
public class RefreshTokenRevoker {

    private final RefreshTokenRepository refreshTokenRepository;

    public RefreshTokenRevoker(RefreshTokenRepository refreshTokenRepository) {
        this.refreshTokenRepository = refreshTokenRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int revokeAllForUser(Long userId, LocalDateTime now) {
        return refreshTokenRepository.revokeAllForUser(userId, now);
    }
}
