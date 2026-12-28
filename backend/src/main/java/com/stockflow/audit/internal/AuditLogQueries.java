package com.stockflow.audit.internal;

import com.stockflow.shared.AuditAction;
import com.stockflow.shared.AuditEntityType;
import com.stockflow.shared.PageResponse;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Repository
@Transactional(readOnly = true)
class AuditLogQueries {

    private static final String SELECT = """
            SELECT a.id, a.entity_type, a.entity_id, a.action, a.actor_id, u.name AS actor_name,
                   a.changes::text AS changes, a.occurred_at
            FROM audit_logs a JOIN users u ON u.id = a.actor_id
            """;

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;

    AuditLogQueries(JdbcClient jdbc, JsonMapper jsonMapper) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
    }

    PageResponse<AuditLogResponse> list(AuditLogFilter filter, Pageable pageable) {
        var conditions = new ArrayList<String>();
        var params = new HashMap<String, Object>();
        if (filter.entityType() != null) {
            conditions.add("a.entity_type = :entityType");
            params.put("entityType", filter.entityType().name());
        }
        if (filter.entityId() != null) {
            conditions.add("a.entity_id = :entityId");
            params.put("entityId", filter.entityId());
        }
        if (filter.actorId() != null) {
            conditions.add("a.actor_id = :actorId");
            params.put("actorId", filter.actorId());
        }
        // período semiaberto: from inclusivo e to exclusivo
        if (filter.from() != null) {
            conditions.add("a.occurred_at >= :from");
            params.put("from", OffsetDateTime.ofInstant(filter.from(), ZoneOffset.UTC));
        }
        if (filter.to() != null) {
            conditions.add("a.occurred_at < :to");
            params.put("to", OffsetDateTime.ofInstant(filter.to(), ZoneOffset.UTC));
        }
        var where = conditions.isEmpty() ? "" : "WHERE " + String.join(" AND ", conditions) + " ";

        var total = jdbc.sql("SELECT count(*) FROM audit_logs a " + where)
                .params(params)
                .query(Long.class)
                .single();
        var content = jdbc.sql(SELECT + where + "ORDER BY a.occurred_at DESC, a.id DESC LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query(this::map)
                .list();
        return PageResponse.of(content, pageable.getPageNumber(), pageable.getPageSize(), total);
    }

    private AuditLogResponse map(ResultSet rs, int rowNum) throws SQLException {
        return new AuditLogResponse(rs.getLong("id"), AuditEntityType.valueOf(rs.getString("entity_type")),
                rs.getLong("entity_id"), AuditAction.valueOf(rs.getString("action")), rs.getLong("actor_id"),
                rs.getString("actor_name"), jsonMapper.readTree(rs.getString("changes")), rs.getTimestamp("occurred_at").toInstant());
    }

    record AuditLogFilter(AuditEntityType entityType, Long entityId, Long actorId, Instant from, Instant to) {
    }
}
