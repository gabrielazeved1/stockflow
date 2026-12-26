package com.stockflow.audit.internal;

import com.stockflow.audit.internal.AuditLogQueries.AuditLogFilter;
import com.stockflow.shared.AuditEntityType;
import com.stockflow.shared.PageResponse;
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
    PageResponse<AuditLogResponse> list(@RequestParam(required = false) AuditEntityType entityType,
            @RequestParam(required = false) Long entityId, @RequestParam(required = false) Long actorId,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
            @ParameterObject Pageable pageable) {
        return queries.list(new AuditLogFilter(entityType, entityId, actorId, from, to), pageable);
    }
}
