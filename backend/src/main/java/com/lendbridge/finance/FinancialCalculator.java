package com.lendbridge.finance;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Reducing-balance EMI engine. All arithmetic uses BigDecimal with DECIMAL128 intermediate precision
 * (34 significant digits); monetary results are rounded HALF_UP to 2 decimal places.
 *
 * EMI = P * r * (1 + r)^n / ((1 + r)^n - 1),  r = annualRatePercent / 12 / 100.
 *
 * Installments 1..n-1: interest = round(opening * r, 2); principal = EMI - interest (capped at opening);
 *                      scheduled = principal + interest; closing = opening - principal.
 * Installment n:       interest = round(opening * r, 2); principal = opening;
 *                      scheduled = opening + interest (absorbs all rounding differences); closing = 0.
 * Zero-rate loans:     EMI = round(P / n, 2) and interest is zero.
 */
public final class FinancialCalculator {

    public static final int MONEY_SCALE = 2;
    public static final RoundingMode MONEY_ROUNDING = RoundingMode.HALF_UP;
    public static final int MAX_TENURE_MONTHS = 600;
    public static final MathContext MC = MathContext.DECIMAL128;

    private FinancialCalculator() {
    }

    public static BigDecimal monthlyRate(BigDecimal annualRatePercent) {
        if (annualRatePercent == null || annualRatePercent.signum() < 0) {
            throw new IllegalArgumentException("Annual rate must not be negative");
        }
        return annualRatePercent.divide(BigDecimal.valueOf(1200), MC);
    }

    /** Exact (unrounded) EMI for the given loan parameters. */
    public static BigDecimal computeEmiUnrounded(BigDecimal principal, BigDecimal annualRatePercent, int tenureMonths) {
        validateInputs(principal, annualRatePercent, tenureMonths);
        BigDecimal monthlyRate = monthlyRate(annualRatePercent);
        if (monthlyRate.signum() == 0) {
            return principal.divide(BigDecimal.valueOf(tenureMonths), MC);
        }
        BigDecimal onePlusR = BigDecimal.ONE.add(monthlyRate, MC);
        BigDecimal power = onePlusR.pow(tenureMonths, MC);
        BigDecimal numerator = principal.multiply(monthlyRate, MC).multiply(power, MC);
        BigDecimal denominator = power.subtract(BigDecimal.ONE, MC);
        return numerator.divide(denominator, MC);
    }

    /** EMI rounded to 2 decimals using HALF_UP. */
    public static BigDecimal computeEmi(BigDecimal principal, BigDecimal annualRatePercent, int tenureMonths) {
        return computeEmiUnrounded(principal, annualRatePercent, tenureMonths).setScale(MONEY_SCALE, MONEY_ROUNDING);
    }

    public static List<GeneratedInstallment> generateSchedule(BigDecimal principal, BigDecimal annualRatePercent,
                                                             int tenureMonths, LocalDate firstDueDate) {
        validateInputs(principal, annualRatePercent, tenureMonths);
        if (firstDueDate == null) {
            throw new IllegalArgumentException("First due date is required");
        }
        BigDecimal emi = computeEmi(principal, annualRatePercent, tenureMonths);
        BigDecimal monthlyRate = monthlyRate(annualRatePercent);
        List<GeneratedInstallment> schedule = new ArrayList<>(tenureMonths);
        BigDecimal opening = principal.setScale(MONEY_SCALE, MONEY_ROUNDING);

        for (int i = 1; i <= tenureMonths; i++) {
            LocalDate dueDate = ScheduleDates.dueDate(firstDueDate, i);
            BigDecimal interest = opening.multiply(monthlyRate, MC).setScale(MONEY_SCALE, MONEY_ROUNDING);
            BigDecimal principalComponent;
            if (i < tenureMonths) {
                principalComponent = emi.subtract(interest);
                if (principalComponent.signum() <= 0) {
                    throw new IllegalStateException("EMI is too small to cover accrued interest for installment " + i);
                }
                if (principalComponent.compareTo(opening) > 0) {
                    principalComponent = opening;
                }
            } else {
                principalComponent = opening;
            }
            BigDecimal scheduled = principalComponent.add(interest);
            BigDecimal closing = opening.subtract(principalComponent);
            schedule.add(new GeneratedInstallment(i, dueDate, opening, scheduled, principalComponent, interest, closing));
            opening = closing;
        }
        return schedule;
    }

    private static void validateInputs(BigDecimal principal, BigDecimal annualRatePercent, int tenureMonths) {
        if (principal == null || principal.signum() <= 0) {
            throw new IllegalArgumentException("Principal must be greater than zero");
        }
        if (principal.stripTrailingZeros().scale() > MONEY_SCALE) {
            throw new IllegalArgumentException("Principal must have at most 2 decimal places");
        }
        if (annualRatePercent == null || annualRatePercent.signum() < 0) {
            throw new IllegalArgumentException("Annual rate must not be negative");
        }
        if (tenureMonths < 1 || tenureMonths > MAX_TENURE_MONTHS) {
            throw new IllegalArgumentException("Tenure must be between 1 and " + MAX_TENURE_MONTHS + " months");
        }
    }
}
