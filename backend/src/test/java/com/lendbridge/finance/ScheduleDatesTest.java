package com.lendbridge.finance;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduleDatesTest {

    @Test
    void firstInstallmentFallsOnFirstDueDate() {
        LocalDate first = LocalDate.of(2026, 5, 17);
        assertThat(ScheduleDates.dueDate(first, 1)).isEqualTo(first);
    }

    @Test
    void sameDayOfMonthIsPreservedForMidMonthDates() {
        LocalDate first = LocalDate.of(2026, 1, 15);
        assertThat(ScheduleDates.dueDate(first, 2)).isEqualTo(LocalDate.of(2026, 2, 15));
        assertThat(ScheduleDates.dueDate(first, 3)).isEqualTo(LocalDate.of(2026, 3, 15));
        assertThat(ScheduleDates.dueDate(first, 13)).isEqualTo(LocalDate.of(2027, 1, 15));
    }

    @Test
    void dayOfMonthIsClampedToShorterMonths() {
        LocalDate first = LocalDate.of(2026, 1, 30);
        assertThat(ScheduleDates.dueDate(first, 1)).isEqualTo(LocalDate.of(2026, 1, 30));
        assertThat(ScheduleDates.dueDate(first, 2)).isEqualTo(LocalDate.of(2026, 2, 28));
        assertThat(ScheduleDates.dueDate(first, 3)).isEqualTo(LocalDate.of(2026, 3, 30));
        assertThat(ScheduleDates.dueDate(first, 4)).isEqualTo(LocalDate.of(2026, 4, 30));
    }

    @Test
    void monthEndFirstDueDateKeepsEveryInstallmentAtMonthEnd() {
        LocalDate first = LocalDate.of(2026, 1, 31);
        assertThat(ScheduleDates.dueDate(first, 1)).isEqualTo(LocalDate.of(2026, 1, 31));
        assertThat(ScheduleDates.dueDate(first, 2)).isEqualTo(LocalDate.of(2026, 2, 28));
        assertThat(ScheduleDates.dueDate(first, 3)).isEqualTo(LocalDate.of(2026, 3, 31));
        assertThat(ScheduleDates.dueDate(first, 4)).isEqualTo(LocalDate.of(2026, 4, 30));
        assertThat(ScheduleDates.dueDate(first, 5)).isEqualTo(LocalDate.of(2026, 5, 31));
        assertThat(ScheduleDates.dueDate(first, 6)).isEqualTo(LocalDate.of(2026, 6, 30));
    }

    @Test
    void monthEndRuleHandlesLeapYears() {
        LocalDate first = LocalDate.of(2028, 1, 31);
        assertThat(ScheduleDates.dueDate(first, 2)).isEqualTo(LocalDate.of(2028, 2, 29));
        assertThat(ScheduleDates.dueDate(first, 3)).isEqualTo(LocalDate.of(2028, 3, 31));

        // Feb 28 2027 is the last day of February, so it is treated as month-end.
        LocalDate febEnd = LocalDate.of(2027, 2, 28);
        assertThat(ScheduleDates.dueDate(febEnd, 2)).isEqualTo(LocalDate.of(2027, 3, 31));
        assertThat(ScheduleDates.dueDate(febEnd, 3)).isEqualTo(LocalDate.of(2027, 4, 30));

        // Feb 28 2028 is NOT month-end (leap year), so the 28th is kept.
        LocalDate feb28Leap = LocalDate.of(2028, 2, 28);
        assertThat(ScheduleDates.dueDate(feb28Leap, 2)).isEqualTo(LocalDate.of(2028, 3, 28));
    }

    @Test
    void handlesYearBoundaries() {
        LocalDate first = LocalDate.of(2026, 12, 31);
        assertThat(ScheduleDates.dueDate(first, 2)).isEqualTo(LocalDate.of(2027, 1, 31));
        assertThat(ScheduleDates.dueDate(first, 3)).isEqualTo(LocalDate.of(2027, 2, 28));
        assertThat(ScheduleDates.dueDate(first, 14)).isEqualTo(LocalDate.of(2028, 1, 31));
    }

    @Test
    void rejectsInstallmentNumbersBelowOne() {
        LocalDate first = LocalDate.of(2026, 1, 31);
        assertThatThrownBy(() -> ScheduleDates.dueDate(first, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScheduleDates.dueDate(first, -3)).isInstanceOf(IllegalArgumentException.class);
    }
}
