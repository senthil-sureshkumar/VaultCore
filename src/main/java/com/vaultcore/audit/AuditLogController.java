package com.vaultcore.audit;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaultcore.common.web.PageResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only, admin-only (the /api/admin/** rule in SecurityConfig). Newest first. */
@RestController
@RequestMapping("/api/admin/audit-log")
@Tag(name = "Admin", description = "Admin-only: deposits, reconciliation and the audit log")
public class AuditLogController {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public AuditLogController(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Operation(summary = "Read the audit log, newest first, optionally filtered by action")
    @GetMapping
    public PageResponse<AuditLogEntry> list(
            @RequestParam(required = false) @Size(max = 50) String action,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        // CAST(? AS VARCHAR) tells Postgres the type of the parameter even when it is null.
        List<AuditLogEntry> rows = jdbc.query("""
                SELECT id, actor_user_id, action, entity_type, entity_id, details::text AS details,
                       ip_address, created_at
                FROM audit_log
                WHERE CAST(? AS VARCHAR) IS NULL OR action = ?
                ORDER BY id DESC
                LIMIT ? OFFSET ?
                """, (rs, i) -> new AuditLogEntry(
                rs.getLong("id"),
                rs.getObject("actor_user_id", UUID.class),
                rs.getString("action"),
                rs.getString("entity_type"),
                rs.getString("entity_id"),
                parse(rs.getString("details")),
                rs.getString("ip_address"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant()),
                action, action, size, (long) page * size);
        Long total = jdbc.queryForObject(
                "SELECT count(*) FROM audit_log WHERE CAST(? AS VARCHAR) IS NULL OR action = ?",
                Long.class, action, action);
        return PageResponse.from(new PageImpl<>(rows, PageRequest.of(page, size), total == null ? 0 : total));
    }

    private com.fasterxml.jackson.databind.JsonNode parse(String json) {
        try {
            return json == null ? null : objectMapper.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException("Corrupt audit details", e);
        }
    }
}
