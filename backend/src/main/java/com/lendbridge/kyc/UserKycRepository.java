package com.lendbridge.kyc;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserKycRepository extends JpaRepository<UserKyc, Long> {

    Optional<UserKyc> findByUserId(Long userId);

    List<UserKyc> findByUserIdIn(Collection<Long> userIds);

    Page<UserKyc> findByStatus(KycStatus status, Pageable pageable);

    long countByStatus(KycStatus status);
}
