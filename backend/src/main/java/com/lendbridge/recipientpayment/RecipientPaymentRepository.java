package com.lendbridge.recipientpayment;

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

public interface RecipientPaymentRepository extends JpaRepository<RecipientPayment, Long>, JpaSpecificationExecutor<RecipientPayment> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from RecipientPayment p where p.id = :id")
    Optional<RecipientPayment> findByIdForUpdate(@Param("id") Long id);

    @Query("select p from RecipientPayment p where p.fundsDisbursedId = :recordId and p.status = :status order by p.paymentDate asc, p.id asc")
    List<RecipientPayment> findByRecordAndStatus(@Param("recordId") Long recordId, @Param("status") PaymentStatus status);

    @Query("select p from RecipientPayment p where p.recipientUserId = :recipientId order by p.paymentDate desc, p.id desc")
    List<RecipientPayment> findByRecipient(@Param("recipientId") Long recipientId);

    @Query("select coalesce(sum(p.amount), 0) from RecipientPayment p where p.status = :status")
    BigDecimal sumByStatus(@Param("status") PaymentStatus status);

    @Query("select coalesce(sum(p.amount), 0) from RecipientPayment p where p.status = :status and p.recipientUserId = :recipientId")
    BigDecimal sumByStatusAndRecipient(@Param("status") PaymentStatus status, @Param("recipientId") Long recipientId);

    @Query("select p from RecipientPayment p where p.status = :status and p.paymentDate between :from and :to order by p.paymentDate asc, p.id asc")
    List<RecipientPayment> findByStatusAndPaymentDateBetween(@Param("status") PaymentStatus status, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select p from RecipientPayment p where p.recipientUserId = :recipientId and p.status = :status and p.paymentDate between :from and :to order by p.paymentDate asc, p.id asc")
    List<RecipientPayment> findByRecipientAndStatusAndPaymentDateBetween(@Param("recipientId") Long recipientId, @Param("status") PaymentStatus status,
                                                                          @Param("from") LocalDate from, @Param("to") LocalDate to);

    long countByStatus(PaymentStatus status);

    List<RecipientPayment> findByPaymentDateBetween(LocalDate from, LocalDate to, org.springframework.data.domain.Sort sort);

    List<RecipientPayment> findByStatusAndPaymentDateBetween(PaymentStatus status, LocalDate from, LocalDate to, org.springframework.data.domain.Sort sort);

    @Query("select distinct p.recipientUserId from RecipientPayment p where p.status = :status")
    Collection<Long> findRecipientIdsWithStatus(@Param("status") PaymentStatus status);

    @Query("select p from RecipientPayment p where p.recipientUserId = :recipientId and p.paymentDate between :from and :to order by p.paymentDate asc, p.id asc")
    List<RecipientPayment> findByRecipientAndPaymentDateBetween(@Param("recipientId") Long recipientId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select coalesce(sum(p.amount), 0) from RecipientPayment p where p.status = :status and p.recipientUserId = :recipientId and p.paymentDate <= :date")
    BigDecimal sumByStatusAndRecipientUpTo(@Param("status") PaymentStatus status, @Param("recipientId") Long recipientId, @Param("date") LocalDate date);
}
