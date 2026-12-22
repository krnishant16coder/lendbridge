package com.lendbridge.finance;

import java.math.BigDecimal;
import java.time.LocalDate;

public record GeneratedInstallment(
        int installmentNumber,
        LocalDate dueDate,
        BigDecimal openingPrincipal,
        BigDecimal scheduledAmount,
        BigDecimal principalComponent,
        BigDecimal accruedAmountComponent,
        BigDecimal closingPrincipal
) {
}
