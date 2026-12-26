package com.stockflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.shared.AuditEntityType;
import com.stockflow.support.TestAudit;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProductAuditTests {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private TestAudit audit;
    private TestUsers.TestUser managerUser;
    private RequestPostProcessor manager;

    @BeforeEach
    void setUp() {
        managerUser = new TestUsers(jdbc).manager();
        manager = tokens.bearer(managerUser);
        audit = new TestAudit(jdbc);
    }

    @Test
    void shouldRecordCreationWithNonNullFields() {
        var categoryId = insertCategory();
        var sku = uniqueSku();

        assertThat(post("""
                {"sku": "%s", "name": "Café", "unit": "PCT", "minQuantity": 2, "description": "500 g",
                 "categoryId": %d, "costPrice": 10, "salePrice": 15.5}
                """.formatted(sku.toLowerCase(), categoryId))).hasStatus(HttpStatus.CREATED);

        var rows = audit.rowsOf(AuditEntityType.PRODUCT, idOf(sku));
        assertThat(rows).hasSize(1);
        var row = rows.getFirst();
        assertThat(row.action()).isEqualTo("CREATED");
        assertThat(row.actorId()).isEqualTo(managerUser.id());
        assertThat(row.changes().path("sku").path("to").asString()).isEqualTo(sku);
        assertThat(row.changes().path("unit").path("to").asString()).isEqualTo("PCT");
        assertThat(row.changes().path("minQuantity").path("to").asString()).isEqualTo("2");
        assertThat(row.changes().path("costPrice").path("to").asString()).isEqualTo("10");
        assertThat(row.changes().path("salePrice").path("to").asString()).isEqualTo("15.5");
        assertThat(row.changes().path("categoryId").path("to").asLong()).isEqualTo(categoryId);
        assertThat(row.changes().path("active").path("to").asBoolean()).isTrue();
    }

    @Test
    void shouldRecordOnlyTheChangedPriceOnUpdate() {
        var sku = uniqueSku();
        var id = createdId(sku, "\"costPrice\": 4, \"salePrice\": 10");

        assertThat(put(id, "{\"name\": \"Produto\", \"costPrice\": 4, \"salePrice\": 12.5, \"version\": 0}"))
                .hasStatusOk();

        var rows = audit.rowsOf(AuditEntityType.PRODUCT, id);
        assertThat(rows).hasSize(2);
        var update = rows.getLast();
        assertThat(update.action()).isEqualTo("UPDATED");
        assertThat(update.changes().propertyNames()).containsExactly("salePrice");
        assertThat(update.changes().path("salePrice").path("from").asString()).isEqualTo("10");
        assertThat(update.changes().path("salePrice").path("to").asString()).isEqualTo("12.5");
    }

    @Test
    void shouldNotRecordUpdateWithoutChanges() {
        var id = createdId(uniqueSku(), "\"salePrice\": 10");

        assertThat(put(id, "{\"name\": \"Produto\", \"salePrice\": 10.00, \"version\": 0}")).hasStatusOk();

        assertThat(audit.rowsOf(AuditEntityType.PRODUCT, id)).hasSize(1);
    }

    @Test
    void shouldRecordDeactivationAndReactivation() {
        var id = createdId(uniqueSku(), "\"salePrice\": 1");

        assertThat(status(id, false)).hasStatusOk();
        assertThat(status(id, true)).hasStatusOk();

        assertThat(audit.rowsOf(AuditEntityType.PRODUCT, id)).extracting(TestAudit.Row::action)
                .containsExactly("CREATED", "DEACTIVATED", "ACTIVATED");
    }

    @Test
    void shouldNotRecordRefusedDeactivation() {
        var id = createdId(uniqueSku(), "\"salePrice\": 1");
        jdbc.sql("UPDATE inventory_balances SET quantity = 3 WHERE product_id = :id").param("id", id).update();
        var before = audit.countAll();

        assertThat(status(id, false)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);

        assertThat(audit.countAll()).isEqualTo(before);
    }

    private MvcTestResult post(String json) {
        return mvc.post().uri("/api/v1/products").contentType(MediaType.APPLICATION_JSON).content(json)
                .with(manager).exchange();
    }

    private MvcTestResult put(long id, String json) {
        return mvc.put().uri("/api/v1/products/{id}", id).contentType(MediaType.APPLICATION_JSON).content(json)
                .with(manager).exchange();
    }

    private MvcTestResult status(long id, boolean active) {
        return mvc.patch().uri("/api/v1/products/{id}/status", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": " + active + "}").with(manager).exchange();
    }

    private long createdId(String sku, String extraFields) {
        assertThat(post("{\"sku\": \"%s\", \"name\": \"Produto\", \"unit\": \"UN\", %s}".formatted(sku, extraFields)))
                .hasStatus(HttpStatus.CREATED);
        return idOf(sku);
    }

    private long idOf(String sku) {
        return jdbc.sql("SELECT id FROM products WHERE sku = :sku").param("sku", sku).query(Long.class).single();
    }

    private long insertCategory() {
        return jdbc.sql("INSERT INTO categories (name) VALUES (:name) RETURNING id")
                .param("name", "Cat " + UUID.randomUUID()).query(Long.class).single();
    }

    private static String uniqueSku() {
        return "AUD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
