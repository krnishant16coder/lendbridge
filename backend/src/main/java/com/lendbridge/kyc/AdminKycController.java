package com.lendbridge.kyc;

import com.lendbridge.common.PageResponse;
import com.lendbridge.exception.ApiException;
import com.lendbridge.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

@RestController
@RequestMapping("/api/v1/admin/kyc")
@Tag(name = "Admin - KYC", description = "Manual KYC review (ADMIN only)")
public class AdminKycController {

    private static final Set<String> SORTABLE = Set.of("submittedAt", "createdAt", "status");

    private final KycService kycService;

    public AdminKycController(KycService kycService) {
        this.kycService = kycService;
    }

    @GetMapping
    @Operation(summary = "List KYC submissions with optional status filter")
    public PageResponse<KycDtos.KycResponse> list(
            @RequestParam(required = false) KycStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return kycService.list(status, ApiException.pageable(page, size, sort, SORTABLE, "submittedAt,desc"));
    }

    @GetMapping("/pending")
    @Operation(summary = "List KYC submissions awaiting review (oldest first)")
    public PageResponse<KycDtos.KycResponse> pending(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return kycService.list(KycStatus.PENDING, ApiException.pageable(page, size, "submittedAt,asc", SORTABLE, "submittedAt,asc"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get KYC detail with documents and review history")
    public KycDtos.KycResponse get(@PathVariable Long id) {
        return kycService.getDetail(id);
    }

    @PatchMapping("/{id}/approve")
    @Operation(summary = "Approve a pending KYC submission")
    public KycDtos.KycResponse approve(@PathVariable Long id) {
        return kycService.approve(id, SecurityUtils.currentUser());
    }

    @PatchMapping("/{id}/reject")
    @Operation(summary = "Reject a pending KYC submission with a reason")
    public KycDtos.KycResponse reject(@PathVariable Long id, @Valid @RequestBody KycDtos.RejectKycRequest request) {
        return kycService.reject(id, request.reason(), SecurityUtils.currentUser());
    }
}
