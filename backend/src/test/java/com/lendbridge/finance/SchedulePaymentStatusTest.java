package com.lendbridge.finance;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class SchedulePaymentStatusTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

    private static SchedulePaymentStatus derive(String scheduled, String paid, LocalDate dueDate) {
        return SchedulePaymentStatus.derive(new BigDecimal(scheduled), new BigDecimal(paid), dueDate, TODAY);
    }

    @Test
    void fullyPaidIsPaidRegardlessOfDueDate() {
        assertThat(derive("1000.00", "1000.00", TODAY.minusDays(30))).isEqualTo(SchedulePaymentStatus.PAID);
        assertThat(derive("1000.00", "1000.00", TODAY)).isEqualTo(SchedulePaymentStatus.PAID);
        assertThat(derive("1000.00", "1000.00", TODAY.plusDays(30))).isEqualTo(SchedulePaymentStatus.PAID);
        assertThat(derive("1000.00", "1000.01", TODAY.minusDays(30))).isEqualTo(SchedulePaymentStatus.PAID);
    }

    @Test
    void unpaidPastDueIsOverdue() {
        assertThat(derive("1000.00", "0.00", TODAY.minusDays(1))).isEqualTo(SchedulePaymentStatus.OVERDUE);
        assertThat(derive("1000.00", "0.00", TODAY.minusYears(1))).isEqualTo(SchedulePaymentStatus.OVERDUE);
    }

    @Test
    void partiallyPaidPastDueIsStillOverdue() {
        assertThat(derive("1000.00", "400.00", TODAY.minusDays(1))).isEqualTo(SchedulePaymentStatus.OVERDUE);
    }

    @Test
    void partiallyPaidNotYetDueIsPartiallyPaid() {
        assertThat(derive("1000.00", "400.00", TODAY)).isEqualTo(SchedulePaymentStatus.PARTIALLY_PAID);
        assertThat(derive("1000.00", "400.00", TODAY.plusDays(1))).isEqualTo(SchedulePaymentStatus.PARTIALLY_PAID);
        assertThat(derive("1000.00", "0.01", TODAY.plusMonths(3))).isEqualTo(SchedulePaymentStatus.PARTIALLY_PAID);
    }

    @Test
    void unpaidDueTodayIsDue() {
        assertThat(derive("1000.00", "0.00", TODAY)).isEqualTo(SchedulePaymentStatus.DUE);
    }

    @Test
    void unpaidFutureIsUpcoming() {
        assertThat(derive("1000.00", "0.00", TODAY.plusDays(1))).isEqualTo(SchedulePaymentStatus.UPCOMING);
        assertThat(derive("1000.00", "0.00", TODAY.plusMonths(6))).isEqualTo(SchedulePaymentStatus.UPCOMING);
    }
}
