package com.stockflow.audit.internal;

import com.stockflow.audit.internal.AuditLogQueries.AuditLogFilter;
import com.stockflow.shared.ApiProblems;
import com.stockflow.shared.AuditEntityType;
import com.stockflow.shared.PageResponse;
import com.stockflow.shared.ProblemType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import java.time.Instant;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/audit-logs")
class AuditLogController {

    private final AuditLogQueries queries;

    AuditLogController(AuditLogQueries queries) {
        this.queries = queries;
    }

    @GetMapping
    @Operation(summary = "Consultar a auditoria",
            description = "Registros de alteração de produtos, categorias, fornecedores e usuários, paginados (padrão 20 por página, "
                    + "máximo 100), do mais recente para o mais antigo. Os registros não podem ser alterados nem apagados.")
    @ApiProblems(value = ProblemType.VALIDATION_ERROR, roles = {"ADMIN"})
    PageResponse<AuditLogResponse> list(
            @Parameter(description = "Só registros deste tipo de entidade", example = "PRODUCT")
            @RequestParam(required = false) AuditEntityType entityType,
            @Parameter(description = "Só registros desta entidade", example = "42")
            @RequestParam(required = false) Long entityId,
            @Parameter(description = "Só alterações feitas por este usuário", example = "7")
            @RequestParam(required = false) Long actorId,
            @Parameter(description = "Início do período, inclusivo (UTC)", example = "2026-12-01T00:00:00Z")
            @RequestParam(required = false) Instant from,
            @Parameter(description = "Fim do período, exclusivo (UTC)", example = "2026-12-31T00:00:00Z")
            @RequestParam(required = false) Instant to,
            @ParameterObject Pageable pageable) {
        return queries.list(new AuditLogFilter(entityType, entityId, actorId, from, to), pageable);
    }
}
