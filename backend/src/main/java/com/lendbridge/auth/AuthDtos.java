package com.lendbridge.auth;

import com.lendbridge.user.UserDtos;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(
            @NotBlank(message = "Email is required") @Email(message = "Email must be valid") String email,
            @NotBlank(message = "Password is required") String password
    ) {
    }

    public record RefreshRequest(String refreshToken) {
    }

    public record LogoutRequest(String refreshToken) {
    }

    public record AcceptInvitationRequest(
            @NotBlank(message = "Invitation token is required") String token,
            @NotBlank(message = "Password is required") @Size(max = 100, message = "Password must be at most 100 characters") String password
    ) {
    }

    public record ForgotPasswordRequest(
            @NotBlank(message = "Email is required") @Email(message = "Email must be valid") String email
    ) {
    }

    public record ResetPasswordRequest(
            @NotBlank(message = "Reset token is required") String token,
            @NotBlank(message = "Password is required") @Size(max = 100, message = "Password must be at most 100 characters") String password
    ) {
    }

    /**
     * For web clients accessToken / refreshToken are omitted (HttpOnly cookies are set instead) and
     * csrfToken is returned. For mobile clients accessToken / refreshToken are returned and csrfToken is omitted.
     */
    public record AuthResponse(
            UserDtos.UserResponse user,
            String tokenType,
            String accessToken,
            String refreshToken,
            Long expiresIn,
            String csrfToken
    ) {
    }

    public record MessageResponse(String message) {
    }
}
