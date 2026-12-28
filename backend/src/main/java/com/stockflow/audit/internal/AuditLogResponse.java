package com.stockflow.audit.internal;

import com.stockflow.shared.AuditAction;
import com.stockflow.shared.AuditEntityType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import tools.jackson.databind.JsonNode;

record AuditLogResponse(
        @Schema(description = "Identificador do registro", example = "310") long id,
        @Schema(description = "Tipo da entidade alterada", example = "PRODUCT") AuditEntityType entityType,
        @Schema(description = "Identificador da entidade alterada", example = "42") long entityId,
        @Schema(description = "Ação realizada", example = "UPDATED") AuditAction action,
        @Schema(description = "Usuário que fez a alteração", example = "7") long actorId,
        @Schema(description = "Nome atual de quem fez a alteração", example = "Ana Souza") String actorName,
        @Schema(description = "Campos alterados, cada um com o valor de origem (from) e o novo (to)",
                example = "{\"active\": {\"from\": true, \"to\": false}}") JsonNode changes,
        @Schema(description = "Quando ocorreu", example = "2026-12-26T12:00:00Z") Instant occurredAt) {
}
