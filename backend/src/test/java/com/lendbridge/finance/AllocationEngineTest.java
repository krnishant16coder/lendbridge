package com.lendbridge.finance;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AllocationEngineTest {

    private static AllocationEngine.Target target(long id, int number, String remaining) {
        return new AllocationEngine.Target(id, number, remaining == null ? null : new BigDecimal(remaining));
    }

    @Test
    void allocatesToOldestInstallmentFirst() {
        List<AllocationEngine.Allocation> result = AllocationEngine.allocate(new BigDecimal("500.00"), List.of(
                target(10, 1, "400.00"),
                target(11, 2, "400.00"),
                target(12, 3, "400.00")));

        assertThat(result).hasSize(2);
        assertThat(result.get(0).scheduleId()).isEqualTo(10);
        assertThat(result.get(0).installmentNumber()).isEqualTo(1);
        assertThat(result.get(0).amount()).isEqualByComparingTo("400.00");
        assertThat(result.get(1).scheduleId()).isEqualTo(11);
        assertThat(result.get(1).installmentNumber()).isEqualTo(2);
        assertThat(result.get(1).amount()).isEqualByComparingTo("100.00");
    }

    @Test
    void supportsPartialPaymentOfFirstInstallment() {
        List<AllocationEngine.Allocation> result = AllocationEngine.allocate(new BigDecimal("125.50"), List.of(
                target(1, 1, "1000.00"),
                target(2, 2, "1000.00")));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).scheduleId()).isEqualTo(1);
        assertThat(result.get(0).amount()).isEqualByComparingTo("125.50");
    }

    @Test
    void allocatesExactlyAcrossMultipleInstallments() {
        List<AllocationEngine.Allocation> result = AllocationEngine.allocate(new BigDecimal("1200.00"), List.of(
                target(1, 1, "1000.00"),
                target(2, 2, "1000.00"),
                target(3, 3, "1000.00")));

        assertThat(result).hasSize(2);
        assertThat(result.get(0).amount()).isEqualByComparingTo("1000.00");
        assertThat(result.get(1).amount()).isEqualByComparingTo("200.00");
    }

    @Test
    void skipsFullyPaidAndNullRemainingInstallments() {
        List<AllocationEngine.Allocation> result = AllocationEngine.allocate(new BigDecimal("300.00"), List.of(
                target(1, 1, "0.00"),
                target(2, 2, null),
                target(3, 3, "-5.00"),
                target(4, 4, "300.00")));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).scheduleId()).isEqualTo(4);
        assertThat(result.get(0).amount()).isEqualByComparingTo("300.00");
    }

    @Test
    void rejectsOverpaymentWithOutstandingAmount() {
        assertThatThrownBy(() -> AllocationEngine.allocate(new BigDecimal("2500.01"), List.of(
                target(1, 1, "1000.00"),
                target(2, 2, "1000.00"),
                target(3, 3, "500.00"))))
                .isInstanceOfSatisfying(AllocationEngine.ExceedsOutstandingException.class,
                        ex -> assertThat(ex.getOutstanding()).isEqualByComparingTo("2500.00"));
    }

    @Test
    void rejectsPaymentWhenNothingIsOutstanding() {
        assertThatThrownBy(() -> AllocationEngine.allocate(new BigDecimal("0.01"), List.of(
                target(1, 1, "0.00"),
                target(2, 2, "0.00"))))
                .isInstanceOfSatisfying(AllocationEngine.ExceedsOutstandingException.class,
                        ex -> assertThat(ex.getOutstanding()).isEqualByComparingTo("0"));
    }

    @Test
    void rejectsNonPositiveAmountsAndEmptyTargets() {
        List<AllocationEngine.Target> targets = List.of(target(1, 1, "100.00"));
        assertThatThrownBy(() -> AllocationEngine.allocate(BigDecimal.ZERO, targets))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AllocationEngine.allocate(new BigDecimal("-10.00"), targets))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AllocationEngine.allocate(null, targets))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AllocationEngine.allocate(new BigDecimal("10.00"), List.of()))
                .isInstanceOf(AllocationEngine.ExceedsOutstandingException.class);
    }

    @Test
    void allocatesToOnlyProvidedTargetsInGivenOrder() {
        // The engine trusts the caller to pass targets ordered by installment number (oldest first).
        List<AllocationEngine.Allocation> result = AllocationEngine.allocate(new BigDecimal("150.00"), List.of(
                target(7, 2, "100.00"),
                target(8, 1, "100.00")));

        assertThat(result).extracting(AllocationEngine.Allocation::scheduleId).containsExactly(7L, 8L);
        assertThat(result).extracting(AllocationEngine.Allocation::amount)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("100.00"), new BigDecimal("50.00"));
    }
}
