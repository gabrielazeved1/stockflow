package com.stockflow.audit.internal;

import com.stockflow.identity.CurrentUser;
import com.stockflow.shared.AuditEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Component
class AuditRecorder {

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;
    private final CurrentUser currentUser;

    AuditRecorder(JdbcClient jdbc, JsonMapper jsonMapper, CurrentUser currentUser) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
        this.currentUser = currentUser;
    }

    // mandatory para que o registro nunca exista sem a alteração que ele descreve
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    void record(AuditEvent event) {
        jdbc.sql("""
                INSERT INTO audit_logs (entity_type, entity_id, action, actor_id, changes)
                VALUES (:entityType, :entityId, :action, :actorId, CAST(:changes AS jsonb))
                """)
                .param("entityType", event.entityType().name())
                .param("entityId", event.entityId())
                .param("action", event.action().name())
                .param("actorId", currentUser.id())
                .param("changes", jsonMapper.writeValueAsString(event.changes()))
                .update();
    }
}
