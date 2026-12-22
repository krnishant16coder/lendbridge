package com.lendbridge.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lendbridge.auth.AuthUser;
import com.lendbridge.common.ClientInfoResolver;
import com.lendbridge.common.RequestContext;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Map;

/**
 * Writes immutable audit records inside the caller's transaction, so an audited operation and
 * its audit entry either both commit or both roll back.
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final AuditLogRepository repository;
    private final ObjectMapper objectMapper;
    private final ClientInfoResolver clientInfoResolver;

    public AuditService(AuditLogRepository repository, ObjectMapper objectMapper, ClientInfoResolver clientInfoResolver) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.clientInfoResolver = clientInfoResolver;
    }

    public void log(AuthUser actor, AuditAction action, String entityType, Long entityId, String summary) {
        log(actor, action, entityType, entityId, summary, null);
    }

    public void log(AuthUser actor, AuditAction action, String entityType, Long entityId, String summary,
                    Map<String, Object> metadata) {
        HttpServletRequest request = currentRequest();
        String ip = request != null ? clientInfoResolver.clientIp(request) : null;
        String metadataJson = null;
        if (metadata != null && !metadata.isEmpty()) {
            try {
                metadataJson = objectMapper.writeValueAsString(metadata);
                if (metadataJson.length() > 4000) {
                    metadataJson = metadataJson.substring(0, 4000);
                }
            } catch (Exception ex) {
                log.warn("Could not serialize audit metadata", ex);
            }
        }
        AuditLog entry = new AuditLog(
                actor != null ? actor.id() : null,
                actor != null ? actor.email() : null,
                action.name(),
                entityType,
                entityId,
                truncate(summary, 500),
                metadataJson,
                ip,
                RequestContext.currentRequestId());
        repository.save(entry);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest();
        }
        return null;
    }
}
