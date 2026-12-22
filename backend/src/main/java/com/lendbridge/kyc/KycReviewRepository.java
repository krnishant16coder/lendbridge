package com.lendbridge.kyc;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface KycReviewRepository extends JpaRepository<KycReview, Long> {

    List<KycReview> findByKycIdOrderByCreatedAtDesc(Long kycId);
}
