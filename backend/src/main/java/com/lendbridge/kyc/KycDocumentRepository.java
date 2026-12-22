package com.lendbridge.kyc;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface KycDocumentRepository extends JpaRepository<KycDocument, Long> {

    List<KycDocument> findByKycIdOrderByUploadedAtAsc(Long kycId);

    List<KycDocument> findByKycIdInOrderByUploadedAtAsc(List<Long> kycIds);

    long countByKycId(Long kycId);
}
