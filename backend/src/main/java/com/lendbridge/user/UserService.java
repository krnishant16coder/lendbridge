package com.lendbridge.user;

import com.lendbridge.audit.AuditAction;
import com.lendbridge.audit.AuditService;
import com.lendbridge.auth.AuthUser;
import com.lendbridge.auth.RefreshTokenRepository;
import com.lendbridge.common.PageResponse;
import com.lendbridge.common.Times;
import com.lendbridge.exception.ApiException;
import com.lendbridge.kyc.KycStatus;
import com.lendbridge.kyc.UserKyc;
import com.lendbridge.kyc.UserKycRepository;
import com.lendbridge.role.RoleName;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final UserKycRepository kycRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AuditService auditService;

    public UserService(UserRepository userRepository, UserKycRepository kycRepository,
                       RefreshTokenRepository refreshTokenRepository, AuditService auditService) {
        this.userRepository = userRepository;
        this.kycRepository = kycRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public User requireUser(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "User not found."));
    }

    @Transactional(readOnly = true)
    public UserDtos.UserResponse getProfile(Long userId) {
        return toResponse(requireUser(userId));
    }

    @Transactional
    public UserDtos.UserResponse updateProfile(AuthUser actor, UserDtos.UpdateProfileRequest request) {
        User user = requireUser(actor.id());
        user.setFullName(request.fullName().trim());
        user.setPhone(request.phone() == null || request.phone().isBlank() ? null : request.phone().trim());
        userRepository.save(user);
        auditService.log(actor, AuditAction.USER_PROFILE_UPDATED, "USER", user.getId(), "User updated their profile details");
        return toResponse(user);
    }

    @Transactional(readOnly = true)
    public PageResponse<UserDtos.UserResponse> list(RoleName role, UserStatus status, String q, Pageable pageable) {
        Specification<User> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (role != null) {
                predicates.add(cb.equal(root.get("role").get("name"), role));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(cb.like(cb.lower(root.get("email")), like), cb.like(cb.lower(root.get("fullName")), like)));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<User> page = userRepository.findAll(spec, pageable);
        Map<Long, KycStatus> kycStatuses = kycStatuses(page.getContent().stream().map(User::getId).toList());
        return PageResponse.of(page, user -> toResponse(user, kycStatuses.getOrDefault(user.getId(), KycStatus.NOT_SUBMITTED)));
    }

    @Transactional(readOnly = true)
    public UserDtos.UserResponse getById(Long id) {
        return toResponse(requireUser(id));
    }

    @Transactional
    public UserDtos.UserResponse setStatus(Long userId, boolean activate, AuthUser actor) {
        User target = requireUser(userId);
        if (target.getId().equals(actor.id())) {
            throw ApiException.unprocessable("CANNOT_MODIFY_SELF", "You cannot change the status of your own account.");
        }
        UserStatus desired = activate ? UserStatus.ACTIVE : UserStatus.INACTIVE;
        if (target.getStatus() == desired) {
            return toResponse(target);
        }
        if (!activate && target.getRole().getName() == RoleName.ADMIN) {
            long activeAdmins = userRepository.countByRoleNameAndStatus(RoleName.ADMIN, UserStatus.ACTIVE);
            if (activeAdmins <= 1) {
                throw ApiException.unprocessable("LAST_ADMIN", "At least one active administrator must remain.");
            }
        }
        target.setStatus(desired);
        userRepository.save(target);
        if (!activate) {
            refreshTokenRepository.revokeAllForUser(target.getId(), Times.now());
        }
        auditService.log(actor, activate ? AuditAction.USER_ACTIVATED : AuditAction.USER_DEACTIVATED, "USER", target.getId(),
                (activate ? "Activated user " : "Deactivated user ") + target.getEmail());
        return toResponse(target);
    }

    @Transactional(readOnly = true)
    public UserDtos.UserResponse toResponse(User user) {
        KycStatus kycStatus = kycRepository.findByUserId(user.getId()).map(UserKyc::getStatus).orElse(KycStatus.NOT_SUBMITTED);
        return toResponse(user, kycStatus);
    }

    public List<UserDtos.UserResponse> toResponses(List<User> users) {
        Map<Long, KycStatus> kycStatuses = kycStatuses(users.stream().map(User::getId).toList());
        return users.stream().map(u -> toResponse(u, kycStatuses.getOrDefault(u.getId(), KycStatus.NOT_SUBMITTED))).toList();
    }

    private UserDtos.UserResponse toResponse(User user, KycStatus kycStatus) {
        return new UserDtos.UserResponse(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(),
                user.getRole().getName(), user.getStatus(), kycStatus, user.getLastLoginAt(), user.getCreatedAt());
    }

    private Map<Long, KycStatus> kycStatuses(List<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, KycStatus> result = new HashMap<>();
        for (UserKyc kyc : kycRepository.findByUserIdIn(userIds)) {
            result.put(kyc.getUserId(), kyc.getStatus());
        }
        return result;
    }
}
