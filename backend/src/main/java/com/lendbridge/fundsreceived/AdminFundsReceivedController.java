package com.lendbridge.fundsreceived;

import com.lendbridge.common.PageResponse;
import com.lendbridge.exception.ApiException;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/admin/funds-received")
@Tag(name = "Admin - Funds Received", description = "Funds received from Funds Providers (provider ledger). ADMIN only.")
public class AdminFundsReceivedController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "dateReceived", "amountProvided", "status", "annualRate", "firstDueDate");

    private final FundsReceivedService service;

    public AdminFundsReceivedController(FundsReceivedService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Create a DRAFT funds received record (does not affect balances until posted)")
    public ResponseEntity<FundsReceivedDtos.FundsReceivedResponse> create(@Valid @RequestBody FundsReceivedDtos.SaveFundsReceivedRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request, SecurityUtils.currentUser()));
    }

    @GetMapping
    @Operation(summary = "List funds received records with filters (status, provider, date received range)")
    public PageResponse<FundsReceivedDtos.FundsReceivedResponse> list(
            @RequestParam(required = false) FundsReceivedStatus status,
            @RequestParam(required = false) Long providerUserId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return service.list(status, providerUserId, from, to,
                ApiException.pageable(page, size, sort, SORTABLE, "createdAt,desc"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a funds received record with its due schedule")
    public FundsReceivedDtos.FundsReceivedResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a DRAFT funds received record (posted records are immutable)")
    public FundsReceivedDtos.FundsReceivedResponse update(@PathVariable Long id,
                                                          @Valid @RequestBody FundsReceivedDtos.SaveFundsReceivedRequest request) {
        return service.updateDraft(id, request, SecurityUtils.currentUser());
    }

    @PostMapping("/{id}/post")
    @Operation(summary = "Post a DRAFT record: generates the reducing-balance schedule and activates it")
    public FundsReceivedDtos.FundsReceivedResponse post(@PathVariable Long id) {
        return service.post(id, SecurityUtils.currentUser());
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel a DRAFT record")
    public FundsReceivedDtos.FundsReceivedResponse cancel(@PathVariable Long id) {
        return service.cancel(id, SecurityUtils.currentUser());
    }
}
