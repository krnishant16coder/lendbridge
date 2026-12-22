package com.lendbridge.schedule;

import com.lendbridge.finance.SchedulePaymentStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class ScheduleDtos {

    private ScheduleDtos() {
    }

    public record ScheduleItemResponse(
            String ledger,
            Long scheduleId,
            Long recordId,
            String recordReference,
            Long accountUserId,
            String accountName,
            String accountEmail,
            String recordStatus,
            int scheduleVersion,
            int installmentNumber,
            LocalDate dueDate,
            BigDecimal openingPrincipal,
            BigDecimal scheduledAmount,
            BigDecimal principalComponent,
            BigDecimal accruedAmountComponent,
            BigDecimal closingPrincipal,
            BigDecimal paidAmount,
            BigDecimal remainingAmount,
            SchedulePaymentStatus paymentStatus,
            long daysOverdue
    ) {
        public static ScheduleItemResponse from(ScheduleQueryRepository.ScheduleRow row) {
            return new ScheduleItemResponse(row.ledger(), row.scheduleId(), row.recordId(), row.recordReference(),
                    row.accountUserId(), row.accountName(), row.accountEmail(), row.recordStatus(), row.scheduleVersion(),
                    row.installmentNumber(), row.dueDate(), row.openingPrincipal(), row.scheduledAmount(),
                    row.principalComponent(), row.accruedAmountComponent(), row.closingPrincipal(), row.paidAmount(),
                    row.remainingAmount(), row.paymentStatus(), row.daysOverdue());
        }
    }
}
