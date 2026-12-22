package com.lendbridge.auth;

import com.lendbridge.common.ClientInfoResolver;
import com.lendbridge.exception.ApiException;
import com.lendbridge.invitation.InvitationDtos;
import com.lendbridge.invitation.InvitationService;
import com.lendbridge.security.CookieService;
import com.lendbridge.user.UserDtos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "Invitation-only authentication. Supports HttpOnly cookie sessions for web and bearer tokens for mobile clients.")
public class AuthController {

    private final AuthService authService;
    private final InvitationService invitationService;
    private final CookieService cookieService;
    private final ClientInfoResolver clientInfoResolver;

    public AuthController(AuthService authService, InvitationService invitationService,
                          CookieService cookieService, ClientInfoResolver clientInfoResolver) {
        this.authService = authService;
        this.invitationService = invitationService;
        this.cookieService = cookieService;
        this.clientInfoResolver = clientInfoResolver;
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate with email and password",
            description = "Web (default): sets HttpOnly lb_access / lb_refresh cookies and returns csrfToken. "
                    + "Mobile (X-Client-Platform: mobile): returns accessToken and refreshToken in the body.")
    public AuthDtos.AuthResponse login(@Valid @RequestBody AuthDtos.LoginRequest request,
                                       @RequestHeader(value = CookieService.CLIENT_PLATFORM_HEADER, required = false) String platform,
                                       HttpServletRequest servletRequest, HttpServletResponse servletResponse) {
        ClientType clientType = ClientType.fromHeader(platform);
        AuthService.IssuedAuth issued = authService.login(request, clientType,
                clientInfoResolver.clientIp(servletRequest), clientInfoResolver.userAgent(servletRequest));
        if (clientType == ClientType.WEB) {
            cookieService.writeAuthCookies(servletResponse, issued.accessToken(), issued.refreshToken(), issued.csrfToken());
            return issued.toWebResponse();
        }
        return issued.toMobileResponse();
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate the refresh token and obtain a new access token",
            description = "Web: reads the lb_refresh cookie. Mobile: send { \"refreshToken\": \"...\" } with X-Client-Platform: mobile. "
                    + "Refresh tokens are single-use; re-use revokes the whole session family.")
    public AuthDtos.AuthResponse refresh(@RequestBody(required = false) AuthDtos.RefreshRequest body,
                                         @RequestHeader(value = CookieService.CLIENT_PLATFORM_HEADER, required = false) String platform,
                                         HttpServletRequest servletRequest, HttpServletResponse servletResponse) {
        ClientType clientType = ClientType.fromHeader(platform);
        String ip = clientInfoResolver.clientIp(servletRequest);
        String userAgent = clientInfoResolver.userAgent(servletRequest);
        if (clientType == ClientType.WEB) {
            String raw = cookieService.readCookie(servletRequest, CookieService.REFRESH_COOKIE);
            try {
                AuthService.IssuedAuth issued = authService.refresh(raw, ClientType.WEB, ip, userAgent);
                cookieService.writeAuthCookies(servletResponse, issued.accessToken(), issued.refreshToken(), issued.csrfToken());
                return issued.toWebResponse();
            } catch (ApiException ex) {
                cookieService.clearAuthCookies(servletResponse);
                throw ex;
            }
        }
        String raw = body != null ? body.refreshToken() : null;
        return authService.refresh(raw, ClientType.MOBILE, ip, userAgent).toMobileResponse();
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke the presented refresh token and clear web cookies")
    public ResponseEntity<Void> logout(@RequestBody(required = false) AuthDtos.LogoutRequest body,
                                       HttpServletRequest servletRequest, HttpServletResponse servletResponse) {
        String fromCookie = cookieService.readCookie(servletRequest, CookieService.REFRESH_COOKIE);
        String token = fromCookie != null ? fromCookie : (body != null ? body.refreshToken() : null);
        authService.logout(token);
        cookieService.clearAuthCookies(servletResponse);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/accept-invitation")
    @Operation(summary = "Accept an invitation and create the account password")
    public ResponseEntity<UserDtos.UserResponse> acceptInvitation(@Valid @RequestBody AuthDtos.AcceptInvitationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.acceptInvitation(request));
    }

    @GetMapping("/invitation")
    @Operation(summary = "Preview an invitation (name, masked email, role) for the acceptance page")
    public InvitationDtos.InvitationPreviewResponse previewInvitation(@RequestParam String token) {
        return invitationService.preview(token);
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Request a password reset email",
            description = "Always responds 202 Accepted so that account existence is not revealed.")
    public ResponseEntity<AuthDtos.MessageResponse> forgotPassword(@Valid @RequestBody AuthDtos.ForgotPasswordRequest request,
                                                                   HttpServletRequest servletRequest) {
        authService.forgotPassword(request, clientInfoResolver.clientIp(servletRequest));
        return ResponseEntity.accepted().body(new AuthDtos.MessageResponse(
                "If an account exists for this email address, password reset instructions have been sent."));
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Reset the password using a single-use reset token")
    public AuthDtos.MessageResponse resetPassword(@Valid @RequestBody AuthDtos.ResetPasswordRequest request) {
        authService.resetPassword(request);
        return new AuthDtos.MessageResponse("Your password has been reset. You can now sign in with your new password.");
    }
}
