package com.lendbridge.payment;

import com.lendbridge.audit.AuditService;
import com.lendbridge.auth.AuthUser;
import com.lendbridge.providerpayment.ProviderPaymentDtos;
import com.lendbridge.providerpayment.ProviderPaymentService;
import com.lendbridge.recipientpayment.RecipientPaymentDtos;
import com.lendbridge.recipientpayment.RecipientPaymentService;
import com.lendbridge.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/payments")
@Tag(name = "Admin - Payment Reversal", description = "Reverse posted payments with a mandatory reason. History is preserved; nothing is deleted.")
public class PaymentReversalController {

    public record ReversePaymentRequest(
            @NotNull(message = "Payment type is required") PaymentType paymentType,
            @NotBlank(message = "A reversal reason is required") @Size(max = 500, message = "Reason must be at most 500 characters") String reason
    ) {
    }

    public record ReverseReasonRequest(
            @NotBlank(message = "A reversal reason is required") @Size(max = 500, message = "Reason must be at most 500 characters") String reason
    ) {
    }

    private final ProviderPaymentService providerPaymentService;
    private final RecipientPaymentService recipientPaymentService;

    public PaymentReversalController(ProviderPaymentService providerPaymentService, RecipientPaymentService recipientPaymentService) {
        this.providerPaymentService = providerPaymentService;
        this.recipientPaymentService = recipientPaymentService;
    }

    @PostMapping("/{id}/reverse")
    @Operation(summary = "Reverse a posted provider or recipient payment",
            description = "Unified endpoint: specify paymentType (PROVIDER or RECIPIENT) in the body. "
                    + "Reversing restores the affected installments and reopens a COMPLETED record to ACTIVE.")
    public Object reverse(@PathVariable Long id, @Valid @RequestBody ReversePaymentRequest request) {
        AuthUser actor = SecurityUtils.currentUser();
        if (request.paymentType() == PaymentType.PROVIDER) {
            return providerPaymentService.reverse(id, request.reason(), actor);
        }
        return recipientPaymentService.reverse(id, request.reason(), actor);
    }
}
