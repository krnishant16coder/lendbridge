package com.lendbridge.finance;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Allocates a payment amount across installments ordered by installment number (oldest first).
 * Supports partial payments, multi-installment allocation and early payments (no rebate is applied).
 */
public final class AllocationEngine {

    public record Target(long scheduleId, int installmentNumber, BigDecimal remainingAmount) {
    }

    public record Allocation(long scheduleId, int installmentNumber, BigDecimal amount) {
    }

    public static class ExceedsOutstandingException extends RuntimeException {
        private final BigDecimal outstanding;

        public ExceedsOutstandingException(BigDecimal outstanding) {
            super("Payment amount exceeds the total outstanding amount of " + outstanding);
            this.outstanding = outstanding;
        }

        public BigDecimal getOutstanding() {
            return outstanding;
        }
    }

    private AllocationEngine() {
    }

    public static List<Allocation> allocate(BigDecimal amount, List<Target> targetsOrderedByInstallment) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Payment amount must be greater than zero");
        }
        BigDecimal left = amount.setScale(2, java.math.RoundingMode.UNNECESSARY);
        List<Allocation> allocations = new ArrayList<>();
        for (Target target : targetsOrderedByInstallment) {
            if (left.signum() == 0) {
                break;
            }
            BigDecimal remaining = target.remainingAmount() == null ? BigDecimal.ZERO : target.remainingAmount();
            if (remaining.signum() <= 0) {
                continue;
            }
            BigDecimal alloc = left.min(remaining).setScale(2, java.math.RoundingMode.UNNECESSARY);
            allocations.add(new Allocation(target.scheduleId(), target.installmentNumber(), alloc));
            left = left.subtract(alloc);
        }
        if (left.signum() > 0) {
            BigDecimal outstanding = targetsOrderedByInstallment.stream()
                    .map(Target::remainingAmount)
                    .filter(r -> r != null && r.signum() > 0)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            throw new ExceedsOutstandingException(outstanding);
        }
        return allocations;
    }
}
