package com.lendbridge.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;

public final class Money {

    public static final int SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    private Money() {
    }

    public static BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(SCALE, ROUNDING);
    }

    public static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(SCALE, ROUNDING);
    }

    public static BigDecimal nz(BigDecimal value) {
        return value == null ? zero() : scale(value);
    }

    /** True when the value has at most two decimal places (i.e. is a valid money amount). */
    public static boolean hasAtMostTwoDecimals(BigDecimal value) {
        return value != null && value.stripTrailingZeros().scale() <= 2;
    }

    public static BigDecimal sum(Collection<BigDecimal> values) {
        return values.stream().map(Money::nz).reduce(zero(), BigDecimal::add);
    }

    public static List<BigDecimal> empty() {
        return List.of();
    }
}
