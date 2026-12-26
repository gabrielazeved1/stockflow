package com.stockflow.support;

import com.stockflow.shared.AuditEntityType;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public class TestAudit {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final JdbcClient jdbc;

    public TestAudit(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Row(long id, String action, long actorId, JsonNode changes) {
    }

    public List<Row> rowsOf(AuditEntityType entityType, long entityId) {
        return jdbc.sql("""
                SELECT id, action, actor_id, changes::text AS changes
                FROM audit_logs WHERE entity_type = :type AND entity_id = :id ORDER BY id
                """)
                .param("type", entityType.name())
                .param("id", entityId)
                .query((rs, rowNum) -> new Row(rs.getLong("id"), rs.getString("action"), rs.getLong("actor_id"),
                        MAPPER.readTree(rs.getString("changes"))))
                .list();
    }

    public long countAll() {
        return jdbc.sql("SELECT count(*) FROM audit_logs").query(Long.class).single();
    }
}
