package com.lendbridge.notification;

import com.lendbridge.audit.AuditService;
import com.lendbridge.common.PageResponse;
import com.lendbridge.common.Times;
import com.lendbridge.exception.ApiException;
import com.lendbridge.role.RoleName;
import com.lendbridge.security.SecurityUtils;
import com.lendbridge.user.User;
import com.lendbridge.user.UserRepository;
import com.lendbridge.user.UserStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class NotificationService {

    private final NotificationRepository repository;
    private final UserRepository userRepository;

    public NotificationService(NotificationRepository repository, UserRepository userRepository) {
        this.repository = repository;
        this.userRepository = userRepository;
    }

    public record NotificationResponse(Long id, NotificationType type, String title, String message,
                                       String entityType, Long entityId, boolean read,
                                       LocalDateTime readAt, LocalDateTime createdAt) {
        static NotificationResponse from(Notification n) {
            return new NotificationResponse(n.getId(), n.getType(), n.getTitle(), n.getMessage(),
                    n.getEntityType(), n.getEntityId(), n.getReadAt() != null, n.getReadAt(), n.getCreatedAt());
        }
    }

    /** Creates an in-app notification unless the same dedupe key was already used for this user. Returns true when created. */
    @Transactional
    public boolean notify(Long userId, NotificationType type, String title, String message,
                          String entityType, Long entityId, String dedupeKey) {
        if (dedupeKey != null && repository.existsByUserIdAndDedupeKey(userId, dedupeKey)) {
            return false;
        }
        repository.save(new Notification(userId, type, title, message, entityType, entityId, dedupeKey));
        return true;
    }

    @Transactional
    public boolean notify(Long userId, NotificationType type, String title, String message, String entityType, Long entityId) {
        return notify(userId, type, title, message, entityType, entityId, null);
    }

    @Transactional
    public void notifyAdmins(Long excludeUserId, NotificationType type, String title, String message,
                             String entityType, Long entityId) {
        for (User admin : userRepository.findByRoleNameAndStatus(RoleName.ADMIN, UserStatus.ACTIVE)) {
            if (excludeUserId == null || !admin.getId().equals(excludeUserId)) {
                notify(admin.getId(), type, title, message, entityType, entityId);
            }
        }
    }

    @Transactional(readOnly = true)
    public PageResponse<NotificationResponse> list(boolean unreadOnly, Pageable pageable) {
        Long userId = SecurityUtils.currentUser().id();
        var page = unreadOnly
                ? repository.findByUserIdAndReadAtIsNullOrderByCreatedAtDesc(userId, pageable)
                : repository.findByUserIdOrderByCreatedAtDesc(userId, pageable);
        return PageResponse.of(page, NotificationResponse::from);
    }

    @Transactional(readOnly = true)
    public long unreadCount() {
        return repository.countByUserIdAndReadAtIsNull(SecurityUtils.currentUser().id());
    }

    @Transactional
    public NotificationResponse markRead(Long id) {
        Long userId = SecurityUtils.currentUser().id();
        Notification notification = repository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> ApiException.notFound("NOTIFICATION_NOT_FOUND", "Notification not found."));
        notification.markRead();
        return NotificationResponse.from(notification);
    }

    @Transactional
    public int markAllRead() {
        return repository.markAllRead(SecurityUtils.currentUser().id(), Times.now());
    }
}
