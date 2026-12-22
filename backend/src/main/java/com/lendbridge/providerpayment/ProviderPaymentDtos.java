package com.lendbridge.providerpayment;

import com.lendbridge.payment.PaymentMethod;
import com.lendbridge.payment.PaymentStatus;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class ProviderPaymentDtos {

    private ProviderPaymentDtos() {
    }

    public record RecordProviderPaymentRequest(
            @NotNull(message = "Funds received record is required") Long fundsReceivedId,
            @NotNull(message = "Payment date is required")
            @PastOrPresent(message = "Payment date cannot be in the future") LocalDate paymentDate,
            @NotNull(message = "Amount is required")
            @DecimalMin(value = "0.01", message = "Amount must be greater than zero")
            @DecimalMax(value = "999999999999.99", message = "Amount must not exceed 999,999,999,999.99")
            @Digits(integer = 12, fraction = 2, message = "Amount must have at most 2 decimal places") BigDecimal amount,
            @Size(max = 100, message = "Reference must be at most 100 characters") String reference,
            @NotNull(message = "Payment method is required") PaymentMethod method,
            @Size(max = 500, message = "Remarks must be at most 500 characters") String remarks
    ) {
    }

    public record AllocationResponse(
            Long scheduleId,
            int installmentNumber,
            BigDecimal amountAllocated,
            boolean reversed
    ) {
    }

    public record ProviderPaymentResponse(
            Long id,
            String systemReference,
            Long providerUserId,
            String providerName,
            Long fundsReceivedId,
            String fundsReceivedReference,
            LocalDate paymentDate,
            BigDecimal amount,
            String reference,
            PaymentMethod method,
            String remarks,
            PaymentStatus status,
            String createdByName,
            LocalDateTime createdAt,
            String reversedByName,
            LocalDateTime reversedAt,
            String reversalReason,
            List<AllocationResponse> allocations
    ) {
    }
}
