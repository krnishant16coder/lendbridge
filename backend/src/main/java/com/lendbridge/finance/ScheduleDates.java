package com.lendbridge.finance;

import java.time.LocalDate;
import java.time.YearMonth;

/**
 * Due date rules:
 *  - Installment 1 falls on firstDueDate.
 *  - Installment i falls on the same day-of-month i-1 months later, clamped to the last day of a
 *    shorter month (e.g. 31 Jan -> 28/29 Feb -> 31 Mar).
 *  - If firstDueDate is the last day of its month, every installment falls on the last day of its month.
 */
public final class ScheduleDates {

    private ScheduleDates() {
    }

    public static LocalDate dueDate(LocalDate firstDueDate, int installmentNumber) {
        if (installmentNumber < 1) {
            throw new IllegalArgumentException("installmentNumber must be >= 1");
        }
        YearMonth base = YearMonth.from(firstDueDate);
        YearMonth target = base.plusMonths(installmentNumber - 1L);
        boolean firstIsMonthEnd = firstDueDate.getDayOfMonth() == base.lengthOfMonth();
        int day = firstIsMonthEnd ? target.lengthOfMonth() : Math.min(firstDueDate.getDayOfMonth(), target.lengthOfMonth());
        return target.atDay(day);
    }
}
