package com.stockflow.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.shared.AuditEvent;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AuditAtomicityTests.FailingAuditListenerConfiguration.class})
class AuditAtomicityTests {

    private static final String FAILING_PREFIX = "FALHA-DE-AUDITORIA-";
    private static final AtomicBoolean RECORD_EXISTED_WHEN_LISTENER_FAILED = new AtomicBoolean();

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private RequestPostProcessor manager;

    @BeforeEach
    void setUp() {
        manager = tokens.bearer(new TestUsers(jdbc).manager());
        RECORD_EXISTED_WHEN_LISTENER_FAILED.set(false);
    }

    // o listener que falha roda depois do gravador, então a linha de auditoria já existe quando a falha acontece
    @Test
    void shouldRollBackTheOperationWhenTheAuditCannotBeCompleted() {
        var name = FAILING_PREFIX + UUID.randomUUID();
        var auditBefore = countAudit();

        var result = createCategory(name);

        assertThat(result).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(RECORD_EXISTED_WHEN_LISTENER_FAILED).isTrue();
        assertThat(jdbc.sql("SELECT count(*) FROM categories WHERE name = :name").param("name", name)
                .query(Long.class).single()).isZero();
        assertThat(countAudit()).isEqualTo(auditBefore);
    }

    @Test
    void shouldRecordOperationAndAuditTogetherWhenNothingFails() {
        var name = "Categoria " + UUID.randomUUID();
        var auditBefore = countAudit();

        var result = createCategory(name);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(jdbc.sql("SELECT count(*) FROM categories WHERE name = :name").param("name", name)
                .query(Long.class).single()).isEqualTo(1);
        assertThat(countAudit()).isEqualTo(auditBefore + 1);
    }

    @Test
    void shouldNotAuditStockMovements() {
        var productId = createProduct();
        var auditBefore = countAudit();

        var result = mvc.post().uri("/api/v1/stock-movements/inbound")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content("{\"productId\": %d, \"quantity\": 4, \"reason\": \"CUSTOMER_RETURN\"}".formatted(productId))
                .with(manager)
                .exchange();

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(countAudit()).isEqualTo(auditBefore);
    }

    private MvcTestResult createCategory(String name) {
        return mvc.post().uri("/api/v1/categories")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"%s\"}".formatted(name))
                .with(manager)
                .exchange();
    }

    // o cadastro do produto gera auditoria, por isso a contagem de referência é tirada depois dele
    private long createProduct() {
        var sku = "ATO-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        var result = mvc.post().uri("/api/v1/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\": \"%s\", \"name\": \"Produto de auditoria\", \"unit\": \"UN\"}".formatted(sku))
                .with(manager)
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return jdbc.sql("SELECT id FROM products WHERE sku = :sku").param("sku", sku).query(Long.class).single();
    }

    private long countAudit() {
        return jdbc.sql("SELECT count(*) FROM audit_logs").query(Long.class).single();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FailingAuditListenerConfiguration {

        @Bean
        FailingAuditListener failingAuditListener(JdbcClient jdbc) {
            return new FailingAuditListener(jdbc);
        }
    }

    static class FailingAuditListener {

        private final JdbcClient jdbc;

        FailingAuditListener(JdbcClient jdbc) {
            this.jdbc = jdbc;
        }

        // ordem mais baixa que a do gravador, para falhar depois que a linha de auditoria já foi inserida
        @EventListener
        @Order(Integer.MAX_VALUE)
        void failForMarkedName(AuditEvent event) {
            if (!event.changes().toString().contains(FAILING_PREFIX)) {
                return;
            }
            var recorded = jdbc.sql("SELECT count(*) FROM audit_logs WHERE entity_type = :type AND entity_id = :id")
                    .param("type", event.entityType().name())
                    .param("id", event.entityId())
                    .query(Long.class)
                    .single();
            RECORD_EXISTED_WHEN_LISTENER_FAILED.set(recorded > 0);
            throw new IllegalStateException("falha simulada depois de gravar a auditoria");
        }
    }
}
