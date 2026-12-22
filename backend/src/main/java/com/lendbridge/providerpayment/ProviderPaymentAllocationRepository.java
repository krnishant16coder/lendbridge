package com.lendbridge.providerpayment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProviderPaymentAllocationRepository extends JpaRepository<ProviderPaymentAllocation, Long> {

    List<ProviderPaymentAllocation> findByPaymentIdOrderByInstallmentNumberAsc(Long paymentId);
}
