package com.lendbridge.providerpayment;

import com.lendbridge.payment.PaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ProviderPaymentRepository extends JpaRepository<ProviderPayment, Long>, JpaSpecificationExecutor<ProviderPayment> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ProviderPayment p where p.id = :id")
    Optional<ProviderPayment> findByIdForUpdate(@Param("id") Long id);

    @Query("select p from ProviderPayment p where p.fundsReceivedId = :recordId and p.status = :status order by p.paymentDate asc, p.id asc")
    List<ProviderPayment> findByRecordAndStatus(@Param("recordId") Long recordId, @Param("status") PaymentStatus status);

    @Query("select p from ProviderPayment p where p.providerUserId = :providerId order by p.paymentDate desc, p.id desc")
    List<ProviderPayment> findByProvider(@Param("providerId") Long providerId);

    @Query("select coalesce(sum(p.amount), 0) from ProviderPayment p where p.status = :status")
    BigDecimal sumByStatus(@Param("status") PaymentStatus status);

    @Query("select coalesce(sum(p.amount), 0) from ProviderPayment p where p.status = :status and p.providerUserId = :providerId")
    BigDecimal sumByStatusAndProvider(@Param("status") PaymentStatus status, @Param("providerId") Long providerId);

    @Query("select p from ProviderPayment p where p.status = :status and p.paymentDate between :from and :to order by p.paymentDate asc, p.id asc")
    List<ProviderPayment> findByStatusAndPaymentDateBetween(@Param("status") PaymentStatus status, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select p from ProviderPayment p where p.status = :status and p.paymentDate between :from and :to and (:providerId is null or p.providerUserId = :providerId) order by p.paymentDate asc, p.id asc")
    List<ProviderPayment> findByStatusAndPaymentDateBetweenAndOptionalProvider(@Param("status") PaymentStatus status, @Param("from") LocalDate from,
                                                                               @Param("to") LocalDate to, @Param("providerId") Long providerId);

    long countByStatus(PaymentStatus status);

    List<ProviderPayment> findByPaymentDateBetween(LocalDate from, LocalDate to, org.springframework.data.domain.Sort sort);

    List<ProviderPayment> findByStatusAndPaymentDateBetween(PaymentStatus status, LocalDate from, LocalDate to, org.springframework.data.domain.Sort sort);

    @Query("select p from ProviderPayment p where p.providerUserId = :providerId and p.paymentDate between :from and :to order by p.paymentDate asc, p.id asc")
    List<ProviderPayment> findByProviderAndStatusAndPaymentDateBetween(@Param("providerId") Long providerId, @Param("status") PaymentStatus status,
                                                                       @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select distinct p.providerUserId from ProviderPayment p where p.status = :status")
    Collection<Long> findProviderIdsWithStatus(@Param("status") PaymentStatus status);

    @Query("select p from ProviderPayment p where p.providerUserId = :providerId and p.paymentDate between :from and :to order by p.paymentDate asc, p.id asc")
    List<ProviderPayment> findByProviderAndPaymentDateBetween(@Param("providerId") Long providerId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select coalesce(sum(p.amount), 0) from ProviderPayment p where p.status = :status and p.providerUserId = :providerId and p.paymentDate <= :date")
    BigDecimal sumByStatusAndProviderUpTo(@Param("status") PaymentStatus status, @Param("providerId") Long providerId, @Param("date") LocalDate date);
}
