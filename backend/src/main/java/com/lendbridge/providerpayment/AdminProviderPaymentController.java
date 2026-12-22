package com.lendbridge.providerpayment;

import com.lendbridge.common.PageResponse;
import com.lendbridge.exception.ApiException;
import com.lendbridge.payment.PaymentReversalController;
import com.lendbridge.payment.PaymentStatus;
import com.lendbridge.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/admin/provider-payments")
@Tag(name = "Admin - Provider Payments", description = "Amounts returned to Funds Providers. ADMIN only.")
public class AdminProviderPaymentController {

    private static final Set<String> SORTABLE = Set.of("paymentDate", "createdAt", "amount", "status");

    private final ProviderPaymentService service;

    public AdminProviderPaymentController(ProviderPaymentService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Record an amount returned to a Funds Provider",
            description = "Allocates the amount to the earliest unpaid installments of the chosen funds received record. Overpayment is rejected.")
    public ResponseEntity<ProviderPaymentDtos.ProviderPaymentResponse> record(
            @Valid @RequestBody ProviderPaymentDtos.RecordProviderPaymentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.record(request, SecurityUtils.currentUser()));
    }

    @GetMapping
    @Operation(summary = "List provider payments with filters (status, provider, record, payment date range)")
    public PageResponse<ProviderPaymentDtos.ProviderPaymentResponse> list(
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(required = false) Long providerUserId,
            @RequestParam(required = false) Long fundsReceivedId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return service.list(status, providerUserId, fundsReceivedId, from, to,
                ApiException.pageable(page, size, sort, SORTABLE, "paymentDate,desc"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a provider payment with its installment allocations")
    public ProviderPaymentDtos.ProviderPaymentResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping("/{id}/reverse")
    @Operation(summary = "Reverse a posted provider payment with a mandatory reason")
    public ProviderPaymentDtos.ProviderPaymentResponse reverse(@PathVariable Long id,
                                                               @Valid @RequestBody PaymentReversalController.ReverseReasonRequest request) {
        return service.reverse(id, request.reason(), SecurityUtils.currentUser());
    }
}
