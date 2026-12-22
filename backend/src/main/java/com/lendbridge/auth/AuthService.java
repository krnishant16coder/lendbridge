package com.lendbridge.auth;

import com.lendbridge.audit.AuditAction;
import com.lendbridge.audit.AuditService;
import com.lendbridge.common.ApiError;
import com.lendbridge.common.Times;
import com.lendbridge.common.Tokens;
import com.lendbridge.config.AppProperties;
import com.lendbridge.exception.ApiException;
import com.lendbridge.invitation.Invitation;
import com.lendbridge.invitation.InvitationDtos;
import com.lendbridge.invitation.InvitationService;
import com.lendbridge.notification.EmailService;
import com.lendbridge.notification.NotificationService;
import com.lendbridge.notification.NotificationType;
import com.lendbridge.role.Role;
import com.lendbridge.role.RoleRepository;
import com.lendbridge.security.JwtService;
import com.lendbridge.user.User;
import com.lendbridge.user.UserDtos;
import com.lendbridge.user.UserRepository;
import com.lendbridge.user.UserService;
import com.lendbridge.user.UserStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final UserService userService;
    private final RoleRepository roleRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final InvitationService invitationService;
    private final RefreshTokenRevoker refreshTokenRevoker;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final NotificationService notificationService;
    private final EmailService emailService;
    private final AppProperties properties;
    /** A valid BCrypt hash used to equalize timing when an email is unknown. */
    private final String dummyHash;

    public AuthService(UserRepository userRepository, UserService userService, RoleRepository roleRepository,
                       RefreshTokenRepository refreshTokenRepository, PasswordResetTokenRepository passwordResetTokenRepository,
                       InvitationService invitationService, RefreshTokenRevoker refreshTokenRevoker,
                       JwtService jwtService, PasswordEncoder passwordEncoder,
                       AuditService auditService, NotificationService notificationService, EmailService emailService,
                       AppProperties properties) {
        this.userRepository = userRepository;
        this.userService = userService;
        this.roleRepository = roleRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.invitationService = invitationService;
        this.refreshTokenRevoker = refreshTokenRevoker;
        this.jwtService = jwtService;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.notificationService = notificationService;
        this.emailService = emailService;
        this.properties = properties;
        this.dummyHash = passwordEncoder.encode("lendbridge-timing-equalizer");
    }

    public record IssuedAuth(UserDtos.UserResponse user, String accessToken, String refreshToken,
                             String csrfToken, long expiresInSeconds) {

        public AuthDtos.AuthResponse toWebResponse() {
            return new AuthDtos.AuthResponse(user, null, null, null, expiresInSeconds, csrfToken);
        }

        public AuthDtos.AuthResponse toMobileResponse() {
            return new AuthDtos.AuthResponse(user, "Bearer", accessToken, refreshToken, expiresInSeconds, null);
        }
    }

    @Transactional
    public IssuedAuth login(AuthDtos.LoginRequest request, ClientType clientType, String ip, String userAgent) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCase(email).orElse(null);
        if (user == null) {
            passwordEncoder.matches(request.password(), dummyHash);
            throw ApiException.unauthorized("INVALID_CREDENTIALS", "Invalid email or password.");
        }
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw ApiException.unauthorized("INVALID_CREDENTIALS", "Invalid email or password.");
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw ApiException.forbidden("ACCOUNT_INACTIVE", "Your account is inactive. Please contact an administrator.");
        }
        user.setLastLoginAt(Times.now());
        userRepository.save(user);
        return issue(user, clientType, ip, userAgent);
    }

    @Transactional
    public IssuedAuth refresh(String rawRefreshToken, ClientType clientType, String ip, String userAgent) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw ApiException.unauthorized("INVALID_REFRESH_TOKEN", "Refresh token is missing. Please sign in again.");
        }
        RefreshToken existing = refreshTokenRepository.findByTokenHash(Tokens.sha256Hex(rawRefreshToken.trim()))
                .orElseThrow(() -> ApiException.unauthorized("INVALID_REFRESH_TOKEN", "Refresh token is invalid. Please sign in again."));
        LocalDateTime now = Times.now();
        if (existing.getRevokedAt() != null) {
            // Re-use of a rotated token: assume theft and revoke the whole token family.
            // Must commit even though this request fails, hence REQUIRES_NEW.
            refreshTokenRevoker.revokeAllForUser(existing.getUserId(), now);
            log.warn("Refresh token reuse detected for user {} - all sessions revoked", existing.getUserId());
            throw ApiException.unauthorized("INVALID_REFRESH_TOKEN", "Refresh token is no longer valid. Please sign in again.");
        }
        if (existing.getExpiresAt().isBefore(now)) {
            throw ApiException.unauthorized("REFRESH_TOKEN_EXPIRED", "Your session has expired. Please sign in again.");
        }
        if (existing.getClientType() != clientType) {
            throw ApiException.unauthorized("INVALID_REFRESH_TOKEN", "Refresh token is invalid. Please sign in again.");
        }
        User user = userRepository.findById(existing.getUserId())
                .orElseThrow(() -> ApiException.unauthorized("INVALID_REFRESH_TOKEN", "Refresh token is invalid. Please sign in again."));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw ApiException.forbidden("ACCOUNT_INACTIVE", "Your account is inactive. Please contact an administrator.");
        }

        String rawNewToken = Tokens.newToken();
        RefreshToken replacement = new RefreshToken(user.getId(), Tokens.sha256Hex(rawNewToken), clientType,
                now.plusDays(properties.getSecurity().getRefreshTokenDays()), now, ip, userAgent);
        refreshTokenRepository.save(replacement);
        existing.revoke(now, replacement.getId());
        refreshTokenRepository.save(existing);

        return buildResult(user, rawNewToken);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        refreshTokenRepository.findByTokenHash(Tokens.sha256Hex(rawRefreshToken.trim())).ifPresent(token -> {
            if (token.getRevokedAt() == null) {
                token.revoke(Times.now(), null);
                refreshTokenRepository.save(token);
            }
        });
    }

    @Transactional
    public UserDtos.UserResponse acceptInvitation(AuthDtos.AcceptInvitationRequest request) {
        Invitation invitation = invitationService.requirePending(request.token());
        String email = invitation.getEmail().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw ApiException.conflict("EMAIL_ALREADY_REGISTERED", "A user with this email address already exists.");
        }
        enforcePasswordPolicy(request.password());
        Role role = roleRepository.findById(invitation.getRoleId())
                .orElseThrow(() -> ApiException.unprocessable("ROLE_NOT_FOUND", "The invitation role no longer exists."));

        User user = new User(email, passwordEncoder.encode(request.password()), invitation.getName(), null, UserStatus.ACTIVE, role);
        userRepository.save(user);
        invitation.markAccepted(user.getId());
        invitationService.saveAccepted(invitation);

        AuthUser actor = new AuthUser(user.getId(), user.getEmail(), user.getFullName(), role.getName());
        auditService.log(actor, AuditAction.INVITATION_ACCEPTED, "USER", user.getId(),
                "Invitation accepted by " + email + " as " + role.getName().name(),
                Map.of("invitationId", invitation.getId(), "role", role.getName().name()));
        notificationService.notify(user.getId(), NotificationType.WELCOME, "Welcome to LendBridge",
                "Your account has been created as " + role.getName().name() + ". Please complete your KYC to get started.",
                "USER", user.getId());
        notificationService.notify(invitation.getInvitedBy(), NotificationType.INVITATION_ACCEPTED, "Invitation accepted",
                invitation.getName() + " (" + email + ") accepted your invitation and joined as " + role.getName().name() + ".",
                "USER", user.getId());
        return userService.toResponse(user);
    }

    @Transactional
    public InvitationDtos.InvitationPreviewResponse previewInvitation(String token) {
        return invitationService.preview(token);
    }

    @Transactional
    public void forgotPassword(AuthDtos.ForgotPasswordRequest request, String ip) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCase(email).orElse(null);
        if (user == null || user.getStatus() != UserStatus.ACTIVE) {
            // Do not reveal whether the account exists.
            return;
        }
        LocalDateTime now = Times.now();
        passwordResetTokenRepository.invalidateActiveForUser(user.getId(), now);
        String rawToken = Tokens.newToken();
        PasswordResetToken token = new PasswordResetToken(user.getId(), Tokens.sha256Hex(rawToken),
                now.plusMinutes(properties.getPasswordResetExpiryMinutes()), now, ip);
        passwordResetTokenRepository.save(token);

        AuthUser actor = new AuthUser(user.getId(), user.getEmail(), user.getFullName(), user.getRole().getName());
        auditService.log(actor, AuditAction.PASSWORD_RESET_REQUESTED, "USER", user.getId(), "Password reset requested for " + email);

        String resetUrl = properties.getAppBaseUrl() + "/reset-password?token=" + rawToken;
        emailService.send(email, "Reset your LendBridge password",
                "Hello " + user.getFullName() + ",\n\nWe received a request to reset your LendBridge password.\n\n"
                        + "Use this link within " + properties.getPasswordResetExpiryMinutes() + " minutes to choose a new password:\n"
                        + resetUrl + "\n\nIf you did not request a password reset you can safely ignore this email.");
    }

    @Transactional
    public void resetPassword(AuthDtos.ResetPasswordRequest request) {
        PasswordResetToken token = passwordResetTokenRepository.findByTokenHash(Tokens.sha256Hex(request.token().trim()))
                .orElseThrow(() -> ApiException.badRequest("INVALID_RESET_TOKEN", "This password reset link is invalid."));
        LocalDateTime now = Times.now();
        if (token.getUsedAt() != null) {
            throw ApiException.badRequest("INVALID_RESET_TOKEN", "This password reset link has already been used.");
        }
        if (token.getExpiresAt().isBefore(now)) {
            throw ApiException.badRequest("RESET_TOKEN_EXPIRED", "This password reset link has expired. Please request a new one.");
        }
        enforcePasswordPolicy(request.password());
        User user = userRepository.findById(token.getUserId())
                .orElseThrow(() -> ApiException.badRequest("INVALID_RESET_TOKEN", "This password reset link is invalid."));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw ApiException.forbidden("ACCOUNT_INACTIVE", "Your account is inactive. Please contact an administrator.");
        }
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        userRepository.save(user);
        token.markUsed(now);
        passwordResetTokenRepository.save(token);
        refreshTokenRepository.revokeAllForUser(user.getId(), now);

        AuthUser actor = new AuthUser(user.getId(), user.getEmail(), user.getFullName(), user.getRole().getName());
        auditService.log(actor, AuditAction.PASSWORD_RESET_COMPLETED, "USER", user.getId(), "Password reset completed for " + user.getEmail());
        emailService.send(user.getEmail(), "Your LendBridge password was changed",
                "Hello " + user.getFullName() + ",\n\nYour LendBridge password has been changed and all active sessions were signed out.\n"
                        + "If you did not make this change, contact support immediately.");
    }

    private IssuedAuth issue(User user, ClientType clientType, String ip, String userAgent) {
        LocalDateTime now = Times.now();
        String rawRefreshToken = Tokens.newToken();
        RefreshToken refreshToken = new RefreshToken(user.getId(), Tokens.sha256Hex(rawRefreshToken), clientType,
                now.plusDays(properties.getSecurity().getRefreshTokenDays()), now, ip, userAgent);
        refreshTokenRepository.save(refreshToken);
        return buildResult(user, rawRefreshToken);
    }

    private IssuedAuth buildResult(User user, String rawRefreshToken) {
        AuthUser principal = new AuthUser(user.getId(), user.getEmail(), user.getFullName(), user.getRole().getName());
        JwtService.AccessToken accessToken = jwtService.generate(principal);
        String csrfToken = Tokens.newToken();
        return new IssuedAuth(userService.toResponse(user), accessToken.token(), rawRefreshToken, csrfToken, accessToken.expiresInSeconds());
    }

    private void enforcePasswordPolicy(String password) {
        List<String> violations = PasswordPolicy.violations(password);
        if (!violations.isEmpty()) {
            throw ApiException.validation("Password does not meet the password policy.",
                    violations.stream().map(v -> new ApiError.FieldErrorItem("password", v)).toList());
        }
    }
}
