package com.lendbridge.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lendbridge.common.PageResponse;
import com.lendbridge.exception.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/admin/audit-logs")
@Tag(name = "Admin - Audit Logs", description = "Immutable audit trail of security and financial actions (ADMIN only)")
public class AdminAuditController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "action", "entityType", "actorEmail");

    public record AuditLogResponse(
            Long id,
            Long actorUserId,
            String actorEmail,
            String action,
            String entityType,
            Long entityId,
            String summary,
            Object metadata,
            String ipAddress,
            String requestId,
            LocalDateTime createdAt
    ) {
    }

    private final AuditLogRepository repository;
    private final ObjectMapper objectMapper;

    public AdminAuditController(AuditLogRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    @Operation(summary = "Search audit logs",
            description = "Filters: action (exact), entityType, entityId, actor (email/name fragment), date range on createdAt, q (summary fragment). "
                    + "Sortable: createdAt, action, entityType, actorEmail.")
    public PageResponse<AuditLogResponse> list(
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) Long entityId,
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        Pageable pageable = ApiException.pageable(page, size, sort, SORTABLE, "createdAt,desc");
        Specification<AuditLog> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (action != null && !action.isBlank()) {
                predicates.add(cb.equal(root.get("action"), action.trim().toUpperCase(Locale.ROOT)));
            }
            if (entityType != null && !entityType.isBlank()) {
                predicates.add(cb.equal(root.get("entityType"), entityType.trim().toUpperCase(Locale.ROOT)));
            }
            if (entityId != null) {
                predicates.add(cb.equal(root.get("entityId"), entityId));
            }
            if (actor != null && !actor.isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("actorEmail")), "%" + actor.trim().toLowerCase(Locale.ROOT) + "%"));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from.atStartOfDay()));
            }
            if (to != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), to.plusDays(1).atStartOfDay()));
            }
            if (q != null && !q.isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("summary")), "%" + q.trim().toLowerCase(Locale.ROOT) + "%"));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<AuditLog> result = repository.findAll(spec, pageable);
        return PageResponse.of(result, this::toResponse);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a single audit log entry")
    public AuditLogResponse get(@PathVariable Long id) {
        return repository.findById(id).map(this::toResponse)
                .orElseThrow(() -> ApiException.notFound("AUDIT_LOG_NOT_FOUND", "Audit log entry not found."));
    }

    private AuditLogResponse toResponse(AuditLog log) {
        Object metadata = null;
        if (log.getMetadata() != null && !log.getMetadata().isBlank()) {
            try {
                metadata = objectMapper.readTree(log.getMetadata());
            } catch (Exception ex) {
                metadata = log.getMetadata();
            }
        }
        return new AuditLogResponse(log.getId(), log.getActorUserId(), log.getActorEmail(), log.getAction(),
                log.getEntityType(), log.getEntityId(), log.getSummary(), metadata, log.getIpAddress(),
                log.getRequestId(), log.getCreatedAt());
    }
}
