package com.lendbridge.recipientschedule;

import com.lendbridge.finance.SchedulePaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public interface RecipientDueScheduleRepository extends JpaRepository<RecipientDueSchedule, Long> {

    List<RecipientDueSchedule> findByFundsDisbursedIdAndScheduleVersionOrderByInstallmentNumberAsc(Long fundsDisbursedId, int scheduleVersion);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from RecipientDueSchedule s where s.fundsDisbursedId = :recordId and s.scheduleVersion = :version order by s.installmentNumber asc")
    List<RecipientDueSchedule> findForUpdate(@Param("recordId") Long recordId, @Param("version") int version);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RecipientDueSchedule s set s.paymentStatus = :status, s.updatedAt = :now "
            + "where s.remainingAmount > 0 and s.dueDate < :today and s.paymentStatus <> :status")
    int markOverdue(@Param("status") SchedulePaymentStatus status, @Param("today") LocalDate today, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RecipientDueSchedule s set s.paymentStatus = :status, s.updatedAt = :now "
            + "where s.remainingAmount > 0 and s.paidAmount > 0 and s.dueDate >= :today and s.paymentStatus <> :status")
    int markPartiallyPaid(@Param("status") SchedulePaymentStatus status, @Param("today") LocalDate today, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RecipientDueSchedule s set s.paymentStatus = :status, s.updatedAt = :now "
            + "where s.remainingAmount > 0 and s.paidAmount = 0 and s.dueDate = :today and s.paymentStatus <> :status")
    int markDue(@Param("status") SchedulePaymentStatus status, @Param("today") LocalDate today, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RecipientDueSchedule s set s.paymentStatus = :status, s.updatedAt = :now "
            + "where s.remainingAmount > 0 and s.paidAmount = 0 and s.dueDate > :today and s.paymentStatus <> :status")
    int markUpcoming(@Param("status") SchedulePaymentStatus status, @Param("today") LocalDate today, @Param("now") LocalDateTime now);

    // ------------------------------------------------------------------ aggregates over posted records (current schedule version)

    @Query(value = """
            SELECT COALESCE(SUM(s.remaining_amount), 0) AS total_outstanding,
                   COALESCE(SUM(CASE WHEN s.accrued_amount_component > s.paid_amount
                                     THEN LEAST(s.remaining_amount, s.accrued_amount_component - s.paid_amount)
                                     ELSE 0 END), 0) AS accrued_outstanding
            FROM recipient_due_schedules s
            JOIN funds_disbursed f ON f.id = s.funds_disbursed_id
            WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version
            """, nativeQuery = true)
    Object[] sumOutstandingAll();

    @Query(value = """
            SELECT COALESCE(SUM(s.remaining_amount), 0) AS total_outstanding,
                   COALESCE(SUM(CASE WHEN s.accrued_amount_component > s.paid_amount
                                     THEN LEAST(s.remaining_amount, s.accrued_amount_component - s.paid_amount)
                                     ELSE 0 END), 0) AS accrued_outstanding
            FROM recipient_due_schedules s
            JOIN funds_disbursed f ON f.id = s.funds_disbursed_id
            WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version
              AND f.recipient_user_id = :recipientId
            """, nativeQuery = true)
    Object[] sumOutstandingByRecipient(@Param("recipientId") Long recipientId);

    @Query(value = """
            SELECT COALESCE(SUM(s.remaining_amount), 0)
            FROM recipient_due_schedules s
            JOIN funds_disbursed f ON f.id = s.funds_disbursed_id
            WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version
              AND s.remaining_amount > 0 AND s.due_date < :today
            """, nativeQuery = true)
    BigDecimal sumOverdueAll(@Param("today") LocalDate today);

    @Query(value = """
            SELECT COALESCE(SUM(s.remaining_amount), 0)
            FROM recipient_due_schedules s
            JOIN funds_disbursed f ON f.id = s.funds_disbursed_id
            WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version
              AND s.remaining_amount > 0 AND s.due_date < :today AND f.recipient_user_id = :recipientId
            """, nativeQuery = true)
    BigDecimal sumOverdueByRecipient(@Param("recipientId") Long recipientId, @Param("today") LocalDate today);

    @Query(value = """
            SELECT COALESCE(SUM(s.remaining_amount), 0)
            FROM recipient_due_schedules s
            JOIN funds_disbursed f ON f.id = s.funds_disbursed_id
            WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version
              AND s.remaining_amount > 0 AND s.due_date BETWEEN :from AND :to
            """, nativeQuery = true)
    BigDecimal sumDueBetweenAll(@Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query(value = """
            SELECT COALESCE(SUM(s.remaining_amount), 0)
            FROM recipient_due_schedules s
            JOIN funds_disbursed f ON f.id = s.funds_disbursed_id
            WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version
              AND s.remaining_amount > 0 AND s.due_date BETWEEN :from AND :to AND f.recipient_user_id = :recipientId
            """, nativeQuery = true)
    BigDecimal sumDueBetweenByRecipient(@Param("recipientId") Long recipientId, @Param("from") LocalDate from, @Param("to") LocalDate to);
}
