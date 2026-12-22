package com.lendbridge.invitation;

import com.lendbridge.audit.AuditAction;
import com.lendbridge.audit.AuditService;
import com.lendbridge.auth.AuthUser;
import com.lendbridge.common.PageResponse;
import com.lendbridge.common.Times;
import com.lendbridge.common.Tokens;
import com.lendbridge.config.AppProperties;
import com.lendbridge.exception.ApiException;
import com.lendbridge.notification.EmailService;
import com.lendbridge.notification.NotificationService;
import com.lendbridge.notification.NotificationType;
import com.lendbridge.role.Role;
import com.lendbridge.role.RoleName;
import com.lendbridge.role.RoleRepository;
import com.lendbridge.user.User;
import com.lendbridge.user.UserRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class InvitationService {

    private final InvitationRepository invitationRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final AuditService auditService;
    private final NotificationService notificationService;
    private final EmailService emailService;
    private final AppProperties properties;

    public InvitationService(InvitationRepository invitationRepository, UserRepository userRepository,
                             RoleRepository roleRepository, AuditService auditService,
                             NotificationService notificationService, EmailService emailService,
                             AppProperties properties) {
        this.invitationRepository = invitationRepository;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.auditService = auditService;
        this.notificationService = notificationService;
        this.emailService = emailService;
        this.properties = properties;
    }

    @Transactional
    public InvitationDtos.InvitationResponse create(InvitationDtos.CreateInvitationRequest request, AuthUser actor) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw ApiException.conflict("EMAIL_ALREADY_REGISTERED", "A user with this email address already exists.");
        }
        expireOverdue();
        if (invitationRepository.existsByEmailIgnoreCaseAndStatus(email, InvitationStatus.PENDING)) {
            throw ApiException.conflict("INVITATION_ALREADY_PENDING", "A pending invitation already exists for this email address.");
        }
        Role role = roleRepository.findByName(request.role())
                .orElseThrow(() -> ApiException.unprocessable("ROLE_NOT_FOUND", "The selected role does not exist."));

        String rawToken = Tokens.newToken();
        LocalDateTime expiresAt = Times.now().plusHours(properties.getInvitationExpiryHours());
        Invitation invitation = new Invitation(request.name().trim(), email, role.getId(), Tokens.sha256Hex(rawToken), expiresAt, actor.id());
        invitationRepository.save(invitation);

        auditService.log(actor, AuditAction.INVITATION_CREATED, "INVITATION", invitation.getId(),
                "Invited " + email + " as " + role.getName().name(), Map.of("email", email, "role", role.getName().name()));

        notificationService.notifyAdmins(actor.id(), NotificationType.INVITATION_SENT, "Invitation sent",
                actor.fullName() + " invited " + email + " as " + role.getName().name() + ".", "INVITATION", invitation.getId());

        String inviteUrl = properties.getAppBaseUrl() + "/accept-invitation?token=" + rawToken;
        emailService.send(email, "You are invited to LendBridge",
                "Hello " + invitation.getName() + ",\n\n" + actor.fullName()
                        + " has invited you to join LendBridge as " + role.getName().name() + ".\n\n"
                        + "Accept your invitation and set your password using this link (valid for "
                        + properties.getInvitationExpiryHours() + " hours):\n" + inviteUrl
                        + "\n\nIf you were not expecting this invitation you can ignore this email.");

        // The raw token is only echoed back when email delivery is disabled (local development),
        // so the invited person can still be onboarded.
        String devInviteUrl = properties.getMail().isEnabled() ? null : inviteUrl;
        return toResponse(invitation, actor.fullName(), devInviteUrl);
    }

    @Transactional
    public PageResponse<InvitationDtos.InvitationResponse> list(InvitationStatus status, String q, Pageable pageable) {
        expireOverdue();
        Specification<Invitation> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(cb.like(cb.lower(root.get("email")), like), cb.like(cb.lower(root.get("name")), like)));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<Invitation> page = invitationRepository.findAll(spec, pageable);
        Map<Long, String> names = userNames(page.getContent().stream().map(Invitation::getInvitedBy).toList());
        Map<Long, RoleName> roles = roleNames();
        return PageResponse.of(page, inv -> toResponse(inv, names.get(inv.getInvitedBy()), roles.get(inv.getRoleId()), null));
    }

    @Transactional
    public InvitationDtos.InvitationResponse revoke(Long id, AuthUser actor) {
        Invitation invitation = invitationRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("INVITATION_NOT_FOUND", "Invitation not found."));
        if (invitation.getStatus() == InvitationStatus.PENDING && invitation.getExpiresAt().isBefore(Times.now())) {
            invitation.markExpired();
            invitationRepository.save(invitation);
            throw ApiException.unprocessable("INVITATION_NOT_PENDING", "The invitation has expired and cannot be revoked.");
        }
        if (invitation.getStatus() != InvitationStatus.PENDING) {
            throw ApiException.unprocessable("INVITATION_NOT_PENDING",
                    "Only pending invitations can be revoked. Current status: " + invitation.getStatus() + ".");
        }
        invitation.markRevoked(actor.id());
        invitationRepository.save(invitation);
        auditService.log(actor, AuditAction.INVITATION_REVOKED, "INVITATION", invitation.getId(),
                "Revoked invitation for " + invitation.getEmail(), Map.of("email", invitation.getEmail()));
        return toResponse(invitation, actor.fullName(), null);
    }

    @Transactional(readOnly = true)
    public InvitationDtos.InvitationPreviewResponse preview(String rawToken) {
        Invitation invitation = findByRawToken(rawToken);
        if (invitation.getStatus() == InvitationStatus.PENDING && invitation.getExpiresAt().isBefore(Times.now())) {
            throw invalidStatus(InvitationStatus.EXPIRED);
        }
        if (invitation.getStatus() != InvitationStatus.PENDING) {
            throw invalidStatus(invitation.getStatus());
        }
        RoleName role = roleRepository.findById(invitation.getRoleId()).map(Role::getName).orElse(null);
        return new InvitationDtos.InvitationPreviewResponse(invitation.getName(), maskEmail(invitation.getEmail()),
                role, invitation.getExpiresAt(), invitation.getStatus());
    }

    /**
     * Validates and returns a pending, non-expired invitation for the raw token.
     */
    @Transactional
    public Invitation requirePending(String rawToken) {
        Invitation invitation = findByRawToken(rawToken);
        if (invitation.getStatus() == InvitationStatus.PENDING && invitation.getExpiresAt().isBefore(Times.now())) {
            invitation.markExpired();
            invitationRepository.save(invitation);
            throw invalidStatus(InvitationStatus.EXPIRED);
        }
        if (invitation.getStatus() != InvitationStatus.PENDING) {
            throw invalidStatus(invitation.getStatus());
        }
        return invitation;
    }

    @Transactional
    public void saveAccepted(Invitation invitation) {
        invitationRepository.save(invitation);
    }

    @Transactional
    public int expireOverdue() {
        return invitationRepository.expireOverdue(InvitationStatus.PENDING, InvitationStatus.EXPIRED, Times.now());
    }

    private Invitation findByRawToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw ApiException.badRequest("INVITATION_TOKEN_REQUIRED", "An invitation token is required.");
        }
        return invitationRepository.findByTokenHash(Tokens.sha256Hex(rawToken.trim()))
                .orElseThrow(() -> ApiException.notFound("INVITATION_NOT_FOUND", "This invitation link is invalid."));
    }

    private ApiException invalidStatus(InvitationStatus status) {
        String message = switch (status) {
            case EXPIRED -> "This invitation has expired. Please ask an administrator for a new invitation.";
            case ACCEPTED -> "This invitation has already been accepted.";
            case REVOKED -> "This invitation has been revoked.";
            default -> "This invitation is no longer valid.";
        };
        return new ApiException(HttpStatus.GONE, "INVITATION_NOT_VALID", message);
    }

    private InvitationDtos.InvitationResponse toResponse(Invitation inv, String invitedByName, String devInviteUrl) {
        RoleName role = roleRepository.findById(inv.getRoleId()).map(Role::getName).orElse(null);
        return toResponse(inv, invitedByName, role, devInviteUrl);
    }

    private InvitationDtos.InvitationResponse toResponse(Invitation inv, String invitedByName, RoleName role, String devInviteUrl) {
        return new InvitationDtos.InvitationResponse(inv.getId(), inv.getName(), inv.getEmail(), role, inv.getStatus(),
                inv.getExpiresAt(), inv.getAcceptedAt(), inv.getRevokedAt(), inv.getCreatedAt(), invitedByName, devInviteUrl);
    }

    private Map<Long, String> userNames(List<Long> ids) {
        List<Long> unique = ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (unique.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> result = new HashMap<>();
        for (User user : userRepository.findAllById(unique)) {
            result.put(user.getId(), user.getFullName());
        }
        return result;
    }

    private Map<Long, RoleName> roleNames() {
        return roleRepository.findAll().stream().collect(Collectors.toMap(Role::getId, Role::getName));
    }

    static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        String local = email.substring(0, at);
        String visible = local.length() <= 2 ? local.substring(0, 1) : local.substring(0, 2);
        return visible + "***" + email.substring(at);
    }

}
