package com.stockflow.audit.internal;

import com.stockflow.shared.AuditAction;
import com.stockflow.shared.AuditEntityType;
import java.time.Instant;
import tools.jackson.databind.JsonNode;

record AuditLogResponse(long id, AuditEntityType entityType, long entityId, AuditAction action, long actorId,
        JsonNode changes, Instant occurredAt) {
}
