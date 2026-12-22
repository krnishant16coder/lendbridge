package com.lendbridge.fundsdisbursed;

import com.lendbridge.finance.CalculationMethod;
import com.lendbridge.finance.SchedulePaymentStatus;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class FundsDisbursedDtos {

    private FundsDisbursedDtos() {
    }

    public record SaveFundsDisbursedRequest(
            @NotNull(message = "Recipient is required") Long recipientUserId,
            @NotNull(message = "Amount disbursed is required")
            @DecimalMin(value = "0.01", message = "Amount disbursed must be greater than zero")
            @DecimalMax(value = "999999999999.99", message = "Amount disbursed must not exceed 999,999,999,999.99")
            @Digits(integer = 12, fraction = 2, message = "Amount disbursed must have at most 2 decimal places") BigDecimal amountDisbursed,
            @NotNull(message = "Disbursement date is required")
            @PastOrPresent(message = "Disbursement date cannot be in the future") LocalDate disbursementDate,
            @NotNull(message = "Agreed annual rate is required")
            @DecimalMin(value = "0.00", message = "Annual rate cannot be negative")
            @DecimalMax(value = "100.00", message = "Annual rate cannot exceed 100%")
            @Digits(integer = 3, fraction = 4, message = "Annual rate must have at most 4 decimal places") BigDecimal annualRate,
            @NotNull(message = "Tenure is required")
            @Min(value = 1, message = "Tenure must be at least 1 month")
            @Max(value = 600, message = "Tenure cannot exceed 600 months") Integer tenureMonths,
            @NotNull(message = "First due date is required") LocalDate firstDueDate,
            @NotNull(message = "Calculation method is required") CalculationMethod calculationMethod,
            @Size(max = 500, message = "Remarks must be at most 500 characters") String remarks
    ) {
    }

    public record InstallmentResponse(
            int installmentNumber,
            LocalDate dueDate,
            BigDecimal openingPrincipal,
            BigDecimal scheduledAmount,
            BigDecimal principalComponent,
            BigDecimal accruedAmountComponent,
            BigDecimal closingPrincipal,
            BigDecimal paidAmount,
            BigDecimal remainingAmount,
            SchedulePaymentStatus paymentStatus
    ) {
    }

    public record FundsDisbursedResponse(
            Long id,
            String reference,
            Long recipientUserId,
            String recipientName,
            String recipientEmail,
            BigDecimal amountDisbursed,
            LocalDate disbursementDate,
            BigDecimal annualRate,
            Integer tenureMonths,
            LocalDate firstDueDate,
            CalculationMethod calculationMethod,
            FundsDisbursedStatus status,
            String remarks,
            int scheduleVersion,
            String createdByName,
            LocalDateTime createdAt,
            LocalDateTime postedAt,
            LocalDateTime cancelledAt,
            BigDecimal totalScheduledAmount,
            BigDecimal totalPaidAmount,
            BigDecimal outstandingAmount,
            List<InstallmentResponse> schedule
    ) {
    }
}
