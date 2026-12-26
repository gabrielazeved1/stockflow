package com.stockflow.audit.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.identity.CurrentUser;
import com.stockflow.shared.AuditAction;
import com.stockflow.shared.AuditEntityType;
import com.stockflow.shared.AuditEvent;
import com.stockflow.shared.ChangeSet;
import com.stockflow.support.TestAudit;
import com.stockflow.support.TestUsers;
import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuditRecorderTests {

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private CurrentUser currentUser;

    private TestAudit audit;
    private long actorId;
    private long entityId;

    @BeforeEach
    void setUp() {
        actorId = new TestUsers(jdbc).admin().id();
        when(currentUser.id()).thenReturn(actorId);
        audit = new TestAudit(jdbc);
        entityId = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE);
    }

    @Test
    void shouldRecordEventWithActorOfCurrentUser() {
        var changes = new ChangeSet().change("name", null, "Café").asMap();

        transaction.executeWithoutResult(status ->
                events.publishEvent(new AuditEvent(AuditEntityType.PRODUCT, entityId, AuditAction.CREATED, changes)));

        var rows = audit.rowsOf(AuditEntityType.PRODUCT, entityId);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().action()).isEqualTo("CREATED");
        assertThat(rows.getFirst().actorId()).isEqualTo(actorId);
        assertThat(rows.getFirst().changes().path("name").path("to").asString()).isEqualTo("Café");
        assertThat(rows.getFirst().changes().path("name").path("from").isNull()).isTrue();
    }

    @Test
    void shouldStoreBigDecimalAsText() {
        var changes = new ChangeSet().change("salePrice", new BigDecimal("10.0000"), new BigDecimal("12.5")).asMap();

        transaction.executeWithoutResult(status ->
                events.publishEvent(new AuditEvent(AuditEntityType.PRODUCT, entityId, AuditAction.UPDATED, changes)));

        var stored = audit.rowsOf(AuditEntityType.PRODUCT, entityId).getFirst().changes().path("salePrice");
        assertThat(stored.path("from").asString()).isEqualTo("10");
        assertThat(stored.path("to").asString()).isEqualTo("12.5");
    }

    @Test
    void shouldRejectEventPublishedOutsideTransaction() {
        var before = audit.countAll();

        assertThatThrownBy(() -> events.publishEvent(
                new AuditEvent(AuditEntityType.PRODUCT, entityId, AuditAction.CREATED, Map.of())))
                .isInstanceOf(IllegalTransactionStateException.class);

        assertThat(audit.countAll()).isEqualTo(before);
    }

    @Test
    void shouldDiscardRecordWhenOuterTransactionRollsBack() {
        transaction.executeWithoutResult(status -> {
            events.publishEvent(new AuditEvent(AuditEntityType.PRODUCT, entityId, AuditAction.CREATED, Map.of()));
            status.setRollbackOnly();
        });

        assertThat(audit.rowsOf(AuditEntityType.PRODUCT, entityId)).isEmpty();
    }
}
