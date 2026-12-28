package com.stockflow.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
import java.time.Instant;
import java.util.List;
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
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MovementQueryTests {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private TestUser alice;
    private TestUser bruno;
    private long notebook;
    private long pen;

    // ids na ordem de gravação: entrada 10 (alice), venda 2 (alice), avaria 1 (bruno) no caderno, entrada 5 (bruno) na caneta
    private List<Movement> notebookMovements;

    record Movement(long id, Instant occurredAt) {
    }

    @BeforeEach
    void setUp() {
        var users = new TestUsers(jdbc);
        alice = users.operator();
        bruno = users.operator();
        var manager = users.manager();
        notebook = createProduct(manager);
        pen = createProduct(manager);

        record(alice, "inbound", notebook, "10", "CUSTOMER_RETURN");
        record(alice, "outbound", notebook, "2", "SALE");
        record(bruno, "outbound", notebook, "1", "DAMAGE");
        record(bruno, "inbound", pen, "5", "CUSTOMER_RETURN");

        notebookMovements = jdbc.sql("SELECT id, occurred_at FROM stock_movements WHERE product_id = :id ORDER BY id")
                .param("id", notebook)
                .query((rs, n) -> new Movement(rs.getLong(1), rs.getTimestamp(2).toInstant()))
                .list();
    }

    @Test
    void shouldFilterByProductFromNewestToOldest() {
        var result = get("/api/v1/stock-movements?productId=" + notebook);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.content[*].id").asArray()
                .containsExactly(id(2), id(1), id(0));
        assertThat(result).bodyJson().extractingPath("$.totalElements").isEqualTo(3);
    }

    @Test
    void shouldFilterByType() {
        var result = get("/api/v1/stock-movements?productId=" + notebook + "&type=OUTBOUND");

        assertThat(result).bodyJson().extractingPath("$.content[*].id").asArray().containsExactly(id(2), id(1));
    }

    @Test
    void shouldFilterByReason() {
        var result = get("/api/v1/stock-movements?productId=" + notebook + "&reason=DAMAGE");

        assertThat(result).bodyJson().extractingPath("$.content[*].id").asArray().containsExactly(id(2));
    }

    @Test
    void shouldFilterByUserAcrossProducts() {
        var result = get("/api/v1/stock-movements?userId=" + bruno.id());

        assertThat(result).bodyJson().extractingPath("$.content[*].productId").asArray()
                .containsExactly((int) pen, (int) notebook);
        assertThat(result).bodyJson().extractingPath("$.content[*].createdBy").asArray()
                .containsOnly((int) bruno.id());
    }

    @Test
    void shouldFilterByHalfOpenPeriod() {
        var from = notebookMovements.get(1).occurredAt();
        var to = notebookMovements.get(2).occurredAt();

        var result = get("/api/v1/stock-movements?productId=%d&from=%s&to=%s".formatted(notebook, from, to));

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.content[*].id").asArray().containsExactly(id(1));
    }

    @Test
    void shouldPaginateHistory() {
        var first = get("/api/v1/stock-movements?productId=" + notebook + "&size=2");
        var second = get("/api/v1/stock-movements?productId=" + notebook + "&size=2&page=1");

        assertThat(first).bodyJson().extractingPath("$.content[*].id").asArray().containsExactly(id(2), id(1));
        assertThat(first).bodyJson().extractingPath("$.totalPages").isEqualTo(2);
        assertThat(first).bodyJson().extractingPath("$.size").isEqualTo(2);
        assertThat(second).bodyJson().extractingPath("$.content[*].id").asArray().containsExactly(id(0));
        assertThat(second).bodyJson().extractingPath("$.page").isEqualTo(1);
    }

    @Test
    void shouldCapPageSizeAt100() {
        var result = get("/api/v1/stock-movements?size=500");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.size").isEqualTo(100);
    }

    @Test
    void shouldRejectUnknownType() {
        var result = get("/api/v1/stock-movements?type=TRANSFER");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
    }

    @Test
    void shouldReturnMovementById() {
        var result = get("/api/v1/stock-movements/" + id(1));

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.id").isEqualTo(id(1));
        assertThat(result).bodyJson().extractingPath("$.reason").isEqualTo("SALE");
        assertThat(result).bodyJson().extractingPath("$.createdBy").isEqualTo((int) alice.id());
        assertThat(result).bodyJson().extractingPath("$.sku").asString().startsWith("HIS-");
    }

    @Test
    void shouldNameProductAndCurrentNameOfAuthor() {
        jdbc.sql("UPDATE users SET name = 'Alice Renomeada' WHERE id = :id").param("id", alice.id()).update();

        var detail = get("/api/v1/stock-movements/" + id(1));
        var list = get("/api/v1/stock-movements?productId=" + notebook);

        assertThat(detail).bodyJson().extractingPath("$.productName").isEqualTo("Produto do histórico");
        assertThat(detail).bodyJson().extractingPath("$.createdByName").isEqualTo("Alice Renomeada");
        assertThat(list).bodyJson().extractingPath("$.content[*].productName").asArray()
                .containsOnly("Produto do histórico");
        assertThat(list).bodyJson().extractingPath("$.content[*].createdByName").asArray()
                .containsExactly("Usuário OPERATOR", "Alice Renomeada", "Alice Renomeada");
    }

    @Test
    void shouldReturnNotFoundForUnknownMovement() {
        var result = get("/api/v1/stock-movements/" + Long.MAX_VALUE);

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/not-found");
    }

    private int id(int index) {
        return (int) notebookMovements.get(index).id();
    }

    private MvcTestResult get(String uri) {
        return mvc.get().uri(uri).with(tokens.bearer(alice)).exchange();
    }

    private void record(TestUser user, String kind, long productId, String quantity, String reason) {
        var result = mvc.post().uri("/api/v1/stock-movements/" + kind)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content("{\"productId\": %d, \"quantity\": %s, \"reason\": \"%s\"}".formatted(productId, quantity, reason))
                .with(tokens.bearer(user))
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
    }

    private long createProduct(TestUser manager) {
        var sku = "HIS-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        var result = mvc.post().uri("/api/v1/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\": \"%s\", \"name\": \"Produto do histórico\", \"unit\": \"UN\"}".formatted(sku))
                .with(tokens.bearer(manager))
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return jdbc.sql("SELECT id FROM products WHERE sku = :sku").param("sku", sku).query(Long.class).single();
    }
}
