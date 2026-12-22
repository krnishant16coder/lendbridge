package com.lendbridge.user;

import com.lendbridge.kyc.KycStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public final class UserDtos {

    private UserDtos() {
    }

    public record UserResponse(
            Long id,
            String fullName,
            String email,
            String phone,
            com.lendbridge.role.RoleName role,
            UserStatus status,
            KycStatus kycStatus,
            LocalDateTime lastLoginAt,
            LocalDateTime createdAt
    ) {
    }

    public record UpdateProfileRequest(
            @NotBlank(message = "Full name is required") @Size(max = 150, message = "Full name must be at most 150 characters") String fullName,
            @Pattern(regexp = "^$|^[0-9+()\\- ]{7,20}$", message = "Phone must contain 7-20 digits and may include +, -, spaces or parentheses") String phone
    ) {
    }
}
