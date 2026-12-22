package com.lendbridge.finance;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FinancialCalculatorTest {

    @Test
    void computesReducingBalanceEmiCorrectly() {
        // EMI = 100000 * 0.01 * 1.01^12 / (1.01^12 - 1) = 8884.878867... -> 8884.88
        BigDecimal emi = FinancialCalculator.computeEmi(new BigDecimal("100000"), new BigDecimal("12"), 12);
        assertThat(emi).isEqualByComparingTo("8884.88");
        assertThat(emi.scale()).isEqualTo(2);
    }

    @Test
    void computesZeroRateEmiAsStraightLine() {
        assertThat(FinancialCalculator.computeEmi(new BigDecimal("12000"), BigDecimal.ZERO, 12))
                .isEqualByComparingTo("1000.00");
        assertThat(FinancialCalculator.computeEmi(new BigDecimal("10000"), BigDecimal.ZERO, 3))
                .isEqualByComparingTo("3333.33");
    }

    @Test
    void computesSingleInstallmentLoan() {
        BigDecimal emi = FinancialCalculator.computeEmi(new BigDecimal("5000"), new BigDecimal("10"), 1);
        // 5000 * (1 + 10/1200) = 5041.6666... -> 5041.67
        assertThat(emi).isEqualByComparingTo("5041.67");

        List<GeneratedInstallment> schedule = FinancialCalculator.generateSchedule(
                new BigDecimal("5000"), new BigDecimal("10"), 1, LocalDate.of(2026, 3, 10));
        assertThat(schedule).hasSize(1);
        GeneratedInstallment only = schedule.get(0);
        assertThat(only.installmentNumber()).isEqualTo(1);
        assertThat(only.accruedAmountComponent()).isEqualByComparingTo("41.67");
        assertThat(only.principalComponent()).isEqualByComparingTo("5000.00");
        assertThat(only.scheduledAmount()).isEqualByComparingTo("5041.67");
        assertThat(only.closingPrincipal()).isEqualByComparingTo("0.00");
    }

    @Test
    void scheduleAmortizesPrincipalExactlyWithFinalInstallmentAdjustment() {
        BigDecimal principal = new BigDecimal("100000.00");
        List<GeneratedInstallment> schedule = FinancialCalculator.generateSchedule(
                principal, new BigDecimal("12"), 12, LocalDate.of(2026, 4, 15));

        assertThat(schedule).hasSize(12);
        assertThat(schedule.get(0).installmentNumber()).isEqualTo(1);
        assertThat(schedule.get(0).openingPrincipal()).isEqualByComparingTo("100000.00");
        assertThat(schedule.get(0).accruedAmountComponent()).isEqualByComparingTo("1000.00");
        assertThat(schedule.get(0).principalComponent()).isEqualByComparingTo("7884.88");
        assertThat(schedule.get(0).scheduledAmount()).isEqualByComparingTo("8884.88");
        assertThat(schedule.get(0).closingPrincipal()).isEqualByComparingTo("92115.12");

        BigDecimal totalPrincipal = BigDecimal.ZERO;
        BigDecimal totalInterest = BigDecimal.ZERO;
        BigDecimal totalScheduled = BigDecimal.ZERO;
        for (int i = 0; i < schedule.size(); i++) {
            GeneratedInstallment line = schedule.get(i);
            assertThat(line.installmentNumber()).isEqualTo(i + 1);
            assertThat(line.scheduledAmount().scale()).isEqualTo(2);
            // scheduled = principal component + interest component, always.
            assertThat(line.scheduledAmount())
                    .isEqualByComparingTo(line.principalComponent().add(line.accruedAmountComponent()));
            // closing principal = opening principal - principal component
            assertThat(line.closingPrincipal())
                    .isEqualByComparingTo(line.openingPrincipal().subtract(line.principalComponent()));
            if (i < schedule.size() - 1) {
                assertThat(line.closingPrincipal()).isGreaterThan(BigDecimal.ZERO);
                // Every regular installment uses the same rounded EMI.
                assertThat(line.scheduledAmount()).isEqualByComparingTo("8884.88");
                // Next opening equals this closing.
                assertThat(schedule.get(i + 1).openingPrincipal()).isEqualByComparingTo(line.closingPrincipal());
            }
            totalPrincipal = totalPrincipal.add(line.principalComponent());
            totalInterest = totalInterest.add(line.accruedAmountComponent());
            totalScheduled = totalScheduled.add(line.scheduledAmount());
        }
        GeneratedInstallment last = schedule.get(11);
        assertThat(last.closingPrincipal()).isEqualByComparingTo("0.00");
        assertThat(last.principalComponent()).isEqualByComparingTo(last.openingPrincipal());
        // All principal is repaid in full.
        assertThat(totalPrincipal).isEqualByComparingTo(principal);
        assertThat(totalScheduled).isEqualByComparingTo(totalPrincipal.add(totalInterest));
        assertThat(totalInterest).isGreaterThan(BigDecimal.ZERO);
    }

    @Test
    void zeroRateScheduleSplitsPrincipalWithRoundingOnlyInFinalInstallment() {
        List<GeneratedInstallment> schedule = FinancialCalculator.generateSchedule(
                new BigDecimal("10000.00"), BigDecimal.ZERO, 3, LocalDate.of(2026, 1, 31));

        assertThat(schedule).hasSize(3);
        assertThat(schedule).allSatisfy(line -> assertThat(line.accruedAmountComponent()).isEqualByComparingTo("0.00"));
        assertThat(schedule.get(0).scheduledAmount()).isEqualByComparingTo("3333.33");
        assertThat(schedule.get(1).scheduledAmount()).isEqualByComparingTo("3333.33");
        assertThat(schedule.get(2).scheduledAmount()).isEqualByComparingTo("3333.34");
        assertThat(schedule.get(2).closingPrincipal()).isEqualByComparingTo("0.00");
        assertThat(schedule.stream().map(GeneratedInstallment::scheduledAmount).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("10000.00");
    }

    @Test
    void lastDayOfMonthScheduleKeepsMonthEndDueDates() {
        List<GeneratedInstallment> schedule = FinancialCalculator.generateSchedule(
                new BigDecimal("9000"), new BigDecimal("9"), 4, LocalDate.of(2028, 1, 31));
        assertThat(schedule).extracting(GeneratedInstallment::dueDate).containsExactly(
                LocalDate.of(2028, 1, 31),
                LocalDate.of(2028, 2, 29),
                LocalDate.of(2028, 3, 31),
                LocalDate.of(2028, 4, 30));
    }

    @Test
    void supportsHighPrecisionRatesAndLongTenures() {
        // 13.75% over 24 months should still balance to the exact principal.
        List<GeneratedInstallment> schedule = FinancialCalculator.generateSchedule(
                new BigDecimal("250000.50"), new BigDecimal("13.75"), 24, LocalDate.of(2026, 6, 30));
        assertThat(schedule).hasSize(24);
        assertThat(schedule.get(23).closingPrincipal()).isEqualByComparingTo("0.00");
        BigDecimal totalPrincipal = schedule.stream().map(GeneratedInstallment::principalComponent)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(totalPrincipal).isEqualByComparingTo("250000.50");
    }

    @Test
    void monthlyRateUsesExactDivision() {
        assertThat(FinancialCalculator.monthlyRate(new BigDecimal("12")))
                .isEqualByComparingTo(new BigDecimal("0.01"));
        // 13.75% / 12 / 100 cannot be represented exactly in decimal: keep full DECIMAL128 precision
        // instead of rounding the monthly rate to 2 decimals (which would yield 0.01 and distort EMI).
        BigDecimal rate = FinancialCalculator.monthlyRate(new BigDecimal("13.75"));
        assertThat(rate).isEqualByComparingTo(new BigDecimal("13.75").divide(BigDecimal.valueOf(1200), FinancialCalculator.MC));
        assertThat(rate).isGreaterThan(new BigDecimal("0.0114"));
        assertThat(rate.precision()).isGreaterThan(10);
    }

    @Test
    void rejectsInvalidInputs() {
        assertThatThrownBy(() -> FinancialCalculator.computeEmi(BigDecimal.ZERO, new BigDecimal("10"), 12))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FinancialCalculator.computeEmi(new BigDecimal("-1"), new BigDecimal("10"), 12))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FinancialCalculator.computeEmi(new BigDecimal("100.123"), new BigDecimal("10"), 12))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FinancialCalculator.computeEmi(new BigDecimal("100"), new BigDecimal("-1"), 12))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FinancialCalculator.computeEmi(new BigDecimal("100"), new BigDecimal("10"), 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FinancialCalculator.computeEmi(new BigDecimal("100"), new BigDecimal("10"), 601))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FinancialCalculator.generateSchedule(new BigDecimal("100"), new BigDecimal("10"), 12, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FinancialCalculator.monthlyRate(new BigDecimal("-0.5")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void roundsEmiHalfUp() {
        // 1.005 style edge: verify HALF_UP rounding is used (not banker's rounding).
        BigDecimal emi = FinancialCalculator.computeEmi(new BigDecimal("100"), BigDecimal.ZERO, 8);
        // 100 / 8 = 12.5 exactly; 100 / 3 = 33.333... -> 33.33; 100 / 6 = 16.666... -> 16.67
        assertThat(emi).isEqualByComparingTo("12.50");
        assertThat(FinancialCalculator.computeEmi(new BigDecimal("100"), BigDecimal.ZERO, 6)).isEqualByComparingTo("16.67");
        assertThat(FinancialCalculator.computeEmi(new BigDecimal("2005"), BigDecimal.ZERO, 2)).isEqualByComparingTo("1002.50");
        // 100.10 / 4 = 25.025 exactly -> HALF_UP gives 25.03 (HALF_EVEN would give 25.02).
        assertThat(FinancialCalculator.computeEmi(new BigDecimal("100.10"), BigDecimal.ZERO, 4)).isEqualByComparingTo("25.03");
    }
}
