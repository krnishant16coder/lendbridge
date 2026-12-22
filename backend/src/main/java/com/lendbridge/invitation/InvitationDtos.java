package com.lendbridge.invitation;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public final class InvitationDtos {

    private InvitationDtos() {
    }

    public record CreateInvitationRequest(
            @NotBlank(message = "Name is required") @Size(max = 150, message = "Name must be at most 150 characters") String name,
            @NotBlank(message = "Email is required") @Email(message = "Email must be valid") @Size(max = 255) String email,
            @NotNull(message = "Role is required") com.lendbridge.role.RoleName role
    ) {
    }

    public record InvitationResponse(
            Long id,
            String name,
            String email,
            com.lendbridge.role.RoleName role,
            InvitationStatus status,
            LocalDateTime expiresAt,
            LocalDateTime acceptedAt,
            LocalDateTime revokedAt,
            LocalDateTime createdAt,
            String invitedByName,
            String inviteUrl
    ) {
    }

    public record InvitationPreviewResponse(
            String name,
            String email,
            com.lendbridge.role.RoleName role,
            LocalDateTime expiresAt,
            InvitationStatus status
    ) {
    }
}
