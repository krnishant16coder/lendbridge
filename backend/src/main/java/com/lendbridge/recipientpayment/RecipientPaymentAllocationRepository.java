package com.lendbridge.recipientpayment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RecipientPaymentAllocationRepository extends JpaRepository<RecipientPaymentAllocation, Long> {

    List<RecipientPaymentAllocation> findByPaymentIdOrderByInstallmentNumberAsc(Long paymentId);
}
