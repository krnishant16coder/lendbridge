package com.lendbridge.fundsdisbursed;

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
@RequestMapping("/api/v1/admin/funds-disbursed")
@Tag(name = "Admin - Funds Disbursed", description = "Funds disbursed to Funds Recipients (recipient ledger). ADMIN only.")
public class AdminFundsDisbursedController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "disbursementDate", "amountDisbursed", "status", "annualRate", "firstDueDate");

    private final FundsDisbursedService service;

    public AdminFundsDisbursedController(FundsDisbursedService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Create a DRAFT funds disbursed record (does not affect balances until posted)")
    public ResponseEntity<FundsDisbursedDtos.FundsDisbursedResponse> create(@Valid @RequestBody FundsDisbursedDtos.SaveFundsDisbursedRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request, SecurityUtils.currentUser()));
    }

    @GetMapping
    @Operation(summary = "List funds disbursed records with filters (status, recipient, disbursement date range)")
    public PageResponse<FundsDisbursedDtos.FundsDisbursedResponse> list(
            @RequestParam(required = false) FundsDisbursedStatus status,
            @RequestParam(required = false) Long recipientUserId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return service.list(status, recipientUserId, from, to,
                ApiException.pageable(page, size, sort, SORTABLE, "createdAt,desc"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a funds disbursed record with its due schedule")
    public FundsDisbursedDtos.FundsDisbursedResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a DRAFT funds disbursed record (posted records are immutable)")
    public FundsDisbursedDtos.FundsDisbursedResponse update(@PathVariable Long id,
                                                            @Valid @RequestBody FundsDisbursedDtos.SaveFundsDisbursedRequest request) {
        return service.updateDraft(id, request, SecurityUtils.currentUser());
    }

    @PostMapping("/{id}/post")
    @Operation(summary = "Post a DRAFT record: generates the reducing-balance schedule and activates it")
    public FundsDisbursedDtos.FundsDisbursedResponse post(@PathVariable Long id) {
        return service.post(id, SecurityUtils.currentUser());
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel a DRAFT record")
    public FundsDisbursedDtos.FundsDisbursedResponse cancel(@PathVariable Long id) {
        return service.cancel(id, SecurityUtils.currentUser());
    }
}
