package com.lendbridge.invitation;

import com.lendbridge.common.PageResponse;
import com.lendbridge.exception.ApiException;
import com.lendbridge.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

@RestController
@RequestMapping("/api/v1/admin/invitations")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin - Invitations", description = "Invite users (registration is invitation-only)")
public class AdminInvitationController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "expiresAt", "status", "email", "name");

    private final InvitationService invitationService;

    public AdminInvitationController(InvitationService invitationService) {
        this.invitationService = invitationService;
    }

    @PostMapping
    @Operation(summary = "Create an invitation", description = "Generates a single-use, hashed, expiring invitation token. "
            + "When email delivery is disabled (local development) the response includes inviteUrl for convenience.")
    public ResponseEntity<InvitationDtos.InvitationResponse> create(@Valid @RequestBody InvitationDtos.CreateInvitationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(invitationService.create(request, SecurityUtils.currentUser()));
    }

    @GetMapping
    @Operation(summary = "List invitations with optional status and text filters")
    public PageResponse<InvitationDtos.InvitationResponse> list(
            @RequestParam(required = false) InvitationStatus status,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return invitationService.list(status, q, ApiException.pageable(page, size, sort, SORTABLE, "createdAt,desc"));
    }

    @PatchMapping("/{id}/revoke")
    @Operation(summary = "Revoke a pending invitation")
    public InvitationDtos.InvitationResponse revoke(@PathVariable Long id) {
        return invitationService.revoke(id, SecurityUtils.currentUser());
    }
}
