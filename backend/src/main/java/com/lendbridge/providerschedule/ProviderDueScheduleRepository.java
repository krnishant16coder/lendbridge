package com.lendbridge.providerschedule;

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

public interface ProviderDueScheduleRepository extends JpaRepository<ProviderDueSchedule, Long> {

    List<ProviderDueSchedule> findByFundsReceivedIdAndScheduleVersionOrderByInstallmentNumberAsc(Long fundsReceivedId, int scheduleVersion);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ProviderDueSchedule s where s.fundsReceivedId = :recordId and s.scheduleVersion = :version order by s.installmentNumber asc")
    List<ProviderDueSchedule> findForUpdate(@Param("recordId") Long recordId, @Param("version") int version);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ProviderDueSchedule s set s.paymentStatus = :status, s.updatedAt = :now "
            + "where s.remainingAmount > 0 and s.dueDate < :today and s.paymentStatus <> :status")
    int markOverdue(@Param("status") SchedulePaymentStatus status, @Param("today") LocalDate today, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ProviderDueSchedule s set s.paymentStatus = :status, s.updatedAt = :now "
            + "where s.remainingAmount > 0 and s.paidAmount > 0 and s.dueDate >= :today and s.paymentStatus <> :status")
    int markPartiallyPaid(@Param("status") SchedulePaymentStatus status, @Param("today") LocalDate today, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ProviderDueSchedule s set s.paymentStatus = :status, s.updatedAt = :now "
            + "where s.remainingAmount > 0 and s.paidAmount = 0 and s.dueDate = :today and s.paymentStatus <> :status")
    int markDue(@Param("status") SchedulePaymentStatus status, @Param("today") LocalDate today, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ProviderDueSchedule s set s.paymentStatus = :status, s.updatedAt = :now "
            + "where s.remainingAmount > 0 and s.paidAmount = 0 and s.dueDate > :today and s.paymentStatus <> :status")
    int markUpcoming(@Param("status") SchedulePaymentStatus status, @Param("today") LocalDate today, @Param("now") LocalDateTime now);

    // ------------------------------------------------------------------ aggregates over posted records (current schedule version)

    @Query(value = """
            SELECT COALESCE(SUM(s.remaining_amount), 0) AS total_outstanding,
                   COALESCE(SUM(CASE WHEN s.accrued_amount_component > s.paid_amount
                                     THEN LEAST(s.remaining_amount, s.accrued_amount_component - s.paid_amount)
                                     ELSE 0 END), 0) AS accrued_outstanding
            FROM provider_due_schedules s
            JOIN funds_received f ON f.id = s.funds_received_id
            WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version
            """, nativeQuery = true)
    Object[] sumOutstandingAll();

    @Query(value = """
            SELECT COALESCE(SUM(s.remaining_amount), 0) AS total_outstanding,
                   COALESCE(SUM(CASE WHEN s.accrued_amount_component > s.paid_amount
                                     THEN LEAST(s.remaining_amount, s.accrued_amount_component - s.paid_amount)
                                     ELSE 0 END), 0) AS accrued_outstanding
            FROM provider_due_schedules s
            JOIN funds_received f ON f.id = s.funds_received_id
            WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version
              AND f.provider_user_id = :providerId
            """, nativeQuery = true)
    Object[] sumOutstandingByProvider(@Param("providerId") Long providerId);

    @Query(value = """
            SELECT COALESCE(SUM(s.remaining_amount), 0)
            FROM provider_due_schedules s
            JOIN funds_received f ON f.id = s.funds_received_id
            WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version
              AND s.remaining_amount > 0 AND s.due_date < :today
            """, nativeQuery = true)
    BigDecimal sumOverdueAll(@Param("today") LocalDate today);

    @Query(value = """
            SELECT COALESCE(SUM(s.remaining_amount), 0)
            FROM provider_due_schedules s
            JOIN funds_received f ON f.id = s.funds_received_id
            WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version
              AND s.remaining_amount > 0 AND s.due_date < :today AND f.provider_user_id = :providerId
            """, nativeQuery = true)
    BigDecimal sumOverdueByProvider(@Param("providerId") Long providerId, @Param("today") LocalDate today);

    @Query(value = """
            SELECT COALESCE(SUM(s.remaining_amount), 0)
            FROM provider_due_schedules s
            JOIN funds_received f ON f.id = s.funds_received_id
            WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version
              AND s.remaining_amount > 0 AND s.due_date BETWEEN :from AND :to
            """, nativeQuery = true)
    BigDecimal sumDueBetweenAll(@Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query(value = """
            SELECT COALESCE(SUM(s.remaining_amount), 0)
            FROM provider_due_schedules s
            JOIN funds_received f ON f.id = s.funds_received_id
            WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version
              AND s.remaining_amount > 0 AND s.due_date BETWEEN :from AND :to AND f.provider_user_id = :providerId
            """, nativeQuery = true)
    BigDecimal sumDueBetweenByProvider(@Param("providerId") Long providerId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query(value = """
            SELECT COALESCE(SUM(s.remaining_amount), 0)
            FROM provider_due_schedules s
            JOIN funds_received f ON f.id = s.funds_received_id
            WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version
              AND s.paid_amount = 0 AND s.due_date < :today
            """, nativeQuery = true)
    BigDecimal sumUnpaidOverduePrincipalAll(@Param("today") LocalDate today);
}
