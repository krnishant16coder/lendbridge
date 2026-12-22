package com.lendbridge.finance;

/**
 * Payment status of a single schedule installment. The status is always derived from the
 * installment's paid amount, due date and the current business date (UTC).
 */
public enum SchedulePaymentStatus {
    UPCOMING,
    DUE,
    PARTIALLY_PAID,
    PAID,
    OVERDUE;

    public static SchedulePaymentStatus derive(java.math.BigDecimal scheduledAmount, java.math.BigDecimal paidAmount,
                                               java.time.LocalDate dueDate, java.time.LocalDate today) {
        java.math.BigDecimal remaining = scheduledAmount.subtract(paidAmount);
        if (remaining.signum() <= 0) {
            return PAID;
        }
        if (dueDate.isBefore(today)) {
            return OVERDUE;
        }
        if (paidAmount.signum() > 0) {
            return PARTIALLY_PAID;
        }
        if (dueDate.isEqual(today)) {
            return DUE;
        }
        return UPCOMING;
    }
}
