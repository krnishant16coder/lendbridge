package com.lendbridge.report;

import com.lendbridge.dashboard.DashboardDtos.PortalRecord;
import com.lendbridge.finance.SchedulePaymentStatus;
import com.lendbridge.kyc.KycStatus;
import com.lendbridge.payment.PaymentMethod;
import com.lendbridge.payment.PaymentStatus;
import com.lendbridge.schedule.ScheduleQueryRepository.ScheduleRow;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class StatementDtos {

    private StatementDtos() {
    }

    public record StatementAccount(
            Long id,
            String fullName,
            String email,
            String phone,
            KycStatus kycStatus,
            LocalDateTime memberSince
    ) {
    }

    public record StatementSummary(
            BigDecimal openingOutstanding,
            BigDecimal principalPostedInception,
            BigDecimal principalPostedInPeriod,
            BigDecimal paymentsInPeriod,
            long paymentsInPeriodCount,
            BigDecimal closingOutstanding,
            BigDecimal overdueAmount,
            long overdueCount,
            BigDecimal dueSoonAmount,
            long dueSoonCount,
            LocalDate nextDueDate,
            BigDecimal nextDueAmount,
            long activeRecords,
            long completedRecords,
            String statementFooter
    ) {
    }

    public record StatementPayment(
            Long paymentId,
            String systemReference,
            Long recordId,
            String recordReference,
            LocalDate paymentDate,
            BigDecimal amount,
            PaymentMethod method,
            PaymentStatus status,
            String reference,
            String remarks,
            LocalDateTime createdAt,
            LocalDateTime reversedAt,
            String reversalReason
    ) {
    }

    public record StatementInstallment(
            Long scheduleId,
            Long recordId,
            String recordReference,
            int installmentNumber,
            LocalDate dueDate,
            BigDecimal scheduledAmount,
            BigDecimal paidAmount,
            BigDecimal remainingAmount,
            SchedulePaymentStatus paymentStatus,
            long daysOverdue
    ) {
        public static StatementInstallment from(ScheduleRow row) {
            return new StatementInstallment(row.scheduleId(), row.recordId(), row.recordReference(), row.installmentNumber(),
                    row.dueDate(), row.scheduledAmount(), row.paidAmount(), row.remainingAmount(), row.paymentStatus(), row.daysOverdue());
        }
    }

    public record StatementResponse(
            String ledger,
            String title,
            String organizationName,
            String currencyCode,
            String currencySymbol,
            LocalDateTime generatedAt,
            LocalDate from,
            LocalDate to,
            StatementAccount account,
            StatementSummary summary,
            List<PortalRecord> records,
            List<StatementPayment> payments,
            List<StatementInstallment> openInstallments
    ) {
    }
}
