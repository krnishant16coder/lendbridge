package com.lendbridge.invitation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface InvitationRepository extends JpaRepository<Invitation, Long>, JpaSpecificationExecutor<Invitation> {

    Optional<Invitation> findByTokenHash(String tokenHash);

    boolean existsByEmailIgnoreCaseAndStatus(String email, InvitationStatus status);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Invitation i set i.status = :expired where i.status = :pending and i.expiresAt < :now")
    int expireOverdue(@Param("pending") InvitationStatus pending, @Param("expired") InvitationStatus expired,
                      @Param("now") LocalDateTime now);
}
