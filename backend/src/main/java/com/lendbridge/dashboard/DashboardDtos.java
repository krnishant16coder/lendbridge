package com.lendbridge.dashboard;

import com.lendbridge.common.References;
import com.lendbridge.finance.SchedulePaymentStatus;
import com.lendbridge.payment.PaymentMethod;
import com.lendbridge.payment.PaymentStatus;
import com.lendbridge.schedule.ScheduleQueryRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class DashboardDtos {

    private DashboardDtos() {
    }

    public record UpcomingDue(
            String ledger,
            Long scheduleId,
            Long recordId,
            String recordReference,
            Long accountUserId,
            String accountName,
            int installmentNumber,
            LocalDate dueDate,
            BigDecimal scheduledAmount,
            BigDecimal paidAmount,
            BigDecimal remainingAmount,
            SchedulePaymentStatus paymentStatus,
            long daysOverdue
    ) {
        public static UpcomingDue from(ScheduleQueryRepository.ScheduleRow row) {
            return new UpcomingDue(row.ledger(), row.scheduleId(), row.recordId(), row.recordReference(), row.accountUserId(),
                    row.accountName(), row.installmentNumber(), row.dueDate(), row.scheduledAmount(), row.paidAmount(),
                    row.remainingAmount(), row.paymentStatus(), row.daysOverdue());
        }
    }

    public record MonthlyPoint(String month, BigDecimal amount) {
    }

    public record AdminMonthlyPoint(String month, BigDecimal fundsReceived, BigDecimal fundsDisbursed,
                                    BigDecimal providerPayments, BigDecimal recipientPayments) {
    }

    public record RecentPayment(
            String ledger,
            Long paymentId,
            String systemReference,
            Long recordId,
            String recordReference,
            Long accountUserId,
            String accountName,
            LocalDate paymentDate,
            BigDecimal amount,
            PaymentMethod method,
            PaymentStatus status,
            String reference,
            LocalDateTime createdAt
    ) {
        public static RecentPayment from(LedgerQueryRepository.PaymentRow row) {
            boolean provider = "PROVIDER".equals(row.ledger());
            return new RecentPayment(row.ledger(), row.paymentId(),
                    provider ? References.providerPayment(row.paymentId()) : References.recipientPayment(row.paymentId()),
                    row.recordId(), provider ? References.fundsReceived(row.recordId()) : References.fundsDisbursed(row.recordId()),
                    row.accountUserId(), row.accountName(), LocalDate.parse(row.paymentDate()), row.amount(),
                    PaymentMethod.valueOf(row.method()), PaymentStatus.valueOf(row.status()), row.reference(), row.createdAt());
        }
    }

    public record ActivityItem(Long id, String actorEmail, String action, String entityType, Long entityId,
                               String summary, LocalDateTime createdAt) {
    }

    public record UserStats(long totalUsers, long activeUsers, long admins, long providers, long recipients, long pendingKyc) {
    }

    public record LedgerStats(
            BigDecimal totalPrincipalPosted,
            long activeRecords,
            long completedRecords,
            BigDecimal totalPaid,
            BigDecimal totalOutstanding,
            BigDecimal principalOutstanding,
            BigDecimal accruedOutstanding,
            BigDecimal overdueAmount,
            long overdueCount,
            BigDecimal dueSoonAmount,
            long dueSoonCount,
            LocalDate nextDueDate,
            BigDecimal nextDueAmount
    ) {
    }

    public record AdminDashboardResponse(
            LocalDate asOf,
            String organizationName,
            String currencyCode,
            String currencySymbol,
            int dueSoonDays,
            int dueReminderDays,
            UserStats users,
            LedgerStats providerLedger,
            LedgerStats recipientLedger,
            List<AdminMonthlyPoint> monthlyFlows,
            List<UpcomingDue> upcomingDues,
            List<UpcomingDue> overdueInstallments,
            List<RecentPayment> recentPayments,
            List<ActivityItem> recentActivity
    ) {
    }

    public record PortalDashboardResponse(
            LocalDate asOf,
            String ledger,
            String currencyCode,
            String currencySymbol,
            int dueSoonDays,
            int dueReminderDays,
            long activeRecords,
            long completedRecords,
            long totalRecords,
            BigDecimal totalPrincipalPosted,
            BigDecimal totalPaid,
            BigDecimal totalOutstanding,
            BigDecimal principalOutstanding,
            BigDecimal accruedOutstanding,
            BigDecimal overdueAmount,
            long overdueCount,
            BigDecimal dueSoonAmount,
            long dueSoonCount,
            LocalDate nextDueDate,
            BigDecimal nextDueAmount,
            BigDecimal paidLast30Days,
            List<MonthlyPoint> monthlyPaid,
            List<UpcomingDue> upcomingDues,
            List<RecentPayment> recentPayments
    ) {
    }

    public record PortalRecord(
            Long id,
            String reference,
            String ledger,
            BigDecimal principalAmount,
            LocalDate startDate,
            BigDecimal annualRate,
            int tenureMonths,
            LocalDate firstDueDate,
            String calculationMethod,
            String status,
            String remarks,
            LocalDateTime postedAt,
            BigDecimal totalScheduledAmount,
            BigDecimal totalPaidAmount,
            BigDecimal outstandingAmount,
            BigDecimal overdueAmount,
            LocalDate nextDueDate,
            int installments,
            int paidInstallments,
            int remainingInstallments
    ) {
        public static PortalRecord from(String ledger, LedgerQueryRepository.RecordSummaryRow row) {
            boolean provider = "PROVIDER".equals(ledger);
            return new PortalRecord(row.id(), provider ? References.fundsReceived(row.id()) : References.fundsDisbursed(row.id()),
                    ledger, row.principalAmount(), row.startDate(), row.annualRate(), row.tenureMonths(), row.firstDueDate(),
                    row.calculationMethod(), row.status(), row.remarks(), row.postedAt(),
                    row.totalScheduledAmount(), row.totalPaidAmount(), row.outstandingAmount(), row.overdueAmount(),
                    row.nextDueDate(), row.installments(), row.paidInstallments(), Math.max(row.installments() - row.paidInstallments(), 0));
        }
    }

    public record AccountResponse(
            com.lendbridge.user.UserDtos.UserResponse profile,
            String ledger,
            String organizationName,
            String currencyCode,
            String currencySymbol,
            int dueSoonDays,
            int dueReminderDays,
            String supportEmail
    ) {
    }

}
