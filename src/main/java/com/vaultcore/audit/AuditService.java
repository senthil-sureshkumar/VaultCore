package com.vaultcore.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Appends to the audit_log table (append-only: a DB trigger rejects UPDATE and DELETE).
 *
 * It joins the caller's transaction, so an audit row and the action it describes commit or roll back
 * together: there can never be a "TRANSFER_COMPLETED" entry for a transfer that did not happen.
 * Failure events (bad login) are recorded by methods marked noRollbackFor, so they commit too.
 */
@Service
public class AuditService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public AuditService(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /** @param actorUserId who did it; null when unknown (e.g. login with an unregistered email) */
    public void record(UUID actorUserId, String action, String entityType, String entityId,
                       Map<String, ?> details) {
        jdbc.update("""
                INSERT INTO audit_log (actor_user_id, action, entity_type, entity_id, details, ip_address)
                VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?)
                """, actorUserId, action, entityType, entityId, toJson(details), currentIp());
    }

    private String toJson(Map<String, ?> details) {
        if (details == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(details);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize audit details", e);
        }
    }

    /**
     * The direct TCP peer address. X-Forwarded-For is deliberately NOT used: any client can fake that
     * header. Behind a trusted reverse proxy you would configure server.forward-headers-strategy instead.
     */
    private static String currentIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest().getRemoteAddr();
        }
        return null;
    }
}
