package com.stockflow.shared;

import java.util.Map;

// o autor não viaja no evento: o módulo audit o lê do usuário autenticado (ADR-0011)
public record AuditEvent(AuditEntityType entityType, long entityId, AuditAction action, Map<String, Object> changes) {
}
