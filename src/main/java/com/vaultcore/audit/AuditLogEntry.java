package com.vaultcore.audit;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;

public record AuditLogEntry(Long id, UUID actorUserId, String action, String entityType, String entityId,
                            JsonNode details, String ipAddress, Instant createdAt) {
}
