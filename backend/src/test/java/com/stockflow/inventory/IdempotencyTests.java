package com.stockflow.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
class IdempotencyTests {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private TestUser operator;
    private long productId;

    @BeforeEach
    void setUp() {
        var users = new TestUsers(jdbc);
        operator = users.operator();
        productId = createProduct(users.manager());
    }

    @Test
    void shouldReplayOriginalMovementForSameKeyAndBody() {
        var key = UUID.randomUUID().toString();
        var body = inbound("5");
        assertThat(post(operator, "inbound", key, body)).hasStatus(HttpStatus.CREATED);
        var originalId = movementId(key);

        var replay = post(operator, "inbound", key, body);

        assertThat(replay).hasStatus(HttpStatus.OK);
        assertThat(replay).hasHeader("Idempotent-Replayed", "true");
        assertThat(replay).bodyJson().extractingPath("$.id").isEqualTo((int) originalId);
        assertThat(balance()).isEqualByComparingTo("5");
        assertThat(movements()).isEqualTo(1);
    }

    @Test
    void shouldNameProductAndAuthorWhenRecordingAndWhenReplaying() {
        var manager = new TestUsers(jdbc).manager();
        renameUser(operator, "Ana Operadora");
        renameUser(manager, "Bruno Gerente");
        var inboundKey = UUID.randomUUID().toString();

        var created = List.of(
                post(operator, "inbound", inboundKey, inbound("5")),
                post(operator, "outbound", UUID.randomUUID().toString(),
                        "{\"productId\": %d, \"quantity\": 1, \"reason\": \"SALE\"}".formatted(productId)),
                post(manager, "adjustments", UUID.randomUUID().toString(),
                        "{\"productId\": %d, \"countedQuantity\": 7, \"justification\": \"Contagem do fim do mês\"}"
                                .formatted(productId)));
        var replay = post(operator, "inbound", inboundKey, inbound("5"));

        for (var result : created) {
            assertThat(result).hasStatus(HttpStatus.CREATED);
            assertThat(result).bodyJson().extractingPath("$.productName").isEqualTo("Produto idempotente");
        }
        assertThat(created.get(0)).bodyJson().extractingPath("$.createdByName").isEqualTo("Ana Operadora");
        assertThat(created.get(1)).bodyJson().extractingPath("$.createdByName").isEqualTo("Ana Operadora");
        assertThat(created.get(2)).bodyJson().extractingPath("$.createdByName").isEqualTo("Bruno Gerente");
        assertThat(replay).hasStatus(HttpStatus.OK);
        assertThat(replay).bodyJson().extractingPath("$.productName").isEqualTo("Produto idempotente");
        assertThat(replay).bodyJson().extractingPath("$.createdByName").isEqualTo("Ana Operadora");
    }

    @Test
    void shouldTreatEquivalentQuantitiesAsTheSameRequest() {
        var key = UUID.randomUUID().toString();
        assertThat(post(operator, "inbound", key, inbound("2"))).hasStatus(HttpStatus.CREATED);

        assertThat(post(operator, "inbound", key, inbound("2.000"))).hasStatus(HttpStatus.OK);
        assertThat(movements()).isEqualTo(1);
    }

    @Test
    void shouldRejectSameKeyWithDifferentBody() {
        var key = UUID.randomUUID().toString();
        assertThat(post(operator, "inbound", key, inbound("5"))).hasStatus(HttpStatus.CREATED);

        var result = post(operator, "inbound", key, inbound("6"));

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/idempotency-key-reused");
        assertThat(balance()).isEqualByComparingTo("5");
    }

    @Test
    void shouldRejectSameKeyReusedForAnotherMovementType() {
        var key = UUID.randomUUID().toString();
        assertThat(post(operator, "inbound", key, inbound("5"))).hasStatus(HttpStatus.CREATED);

        var result = post(operator, "outbound", key, "{\"productId\": %d, \"quantity\": 5, \"reason\": \"SALE\"}"
                .formatted(productId));

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(balance()).isEqualByComparingTo("5");
    }

    @Test
    void shouldScopeKeysByUser() {
        var key = UUID.randomUUID().toString();
        var other = new TestUsers(jdbc).operator();

        assertThat(post(operator, "inbound", key, inbound("1"))).hasStatus(HttpStatus.CREATED);
        assertThat(post(other, "inbound", key, inbound("1"))).hasStatus(HttpStatus.CREATED);

        assertThat(balance()).isEqualByComparingTo("2");
    }

    @Test
    void shouldReplayEvenAfterProductIsDeactivated() {
        var key = UUID.randomUUID().toString();
        assertThat(post(operator, "inbound", key, inbound("1"))).hasStatus(HttpStatus.CREATED);
        jdbc.sql("UPDATE products SET active = false WHERE id = :id").param("id", productId).update();

        assertThat(post(operator, "inbound", key, inbound("1"))).hasStatus(HttpStatus.OK);
    }

    @ParameterizedTest
    @ValueSource(strings = {"chave/invalida", "chave com espaço", "ação"})
    void shouldRejectKeyWithInvalidCharacters(String key) {
        var result = post(operator, "inbound", key, inbound("1"));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
    }

    @Test
    void shouldRejectKeyLongerThan64Characters() {
        var result = post(operator, "inbound", "a".repeat(65), inbound("1"));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(movements()).isZero();
    }

    private String inbound(String quantity) {
        return "{\"productId\": %d, \"quantity\": %s, \"reason\": \"CUSTOMER_RETURN\"}".formatted(productId, quantity);
    }

    private MvcTestResult post(TestUser user, String kind, String key, String body) {
        return mvc.post().uri("/api/v1/stock-movements/" + kind)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", key)
                .content(body)
                .with(tokens.bearer(user))
                .exchange();
    }

    private long createProduct(TestUser manager) {
        var sku = "IDP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        var result = mvc.post().uri("/api/v1/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\": \"%s\", \"name\": \"Produto idempotente\", \"unit\": \"UN\"}".formatted(sku))
                .with(tokens.bearer(manager))
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return jdbc.sql("SELECT id FROM products WHERE sku = :sku").param("sku", sku).query(Long.class).single();
    }

    private void renameUser(TestUser user, String name) {
        jdbc.sql("UPDATE users SET name = :name WHERE id = :id").param("name", name).param("id", user.id()).update();
    }

    private long movementId(String key) {
        return jdbc.sql("SELECT id FROM stock_movements WHERE idempotency_key = :key AND created_by = :user")
                .param("key", key)
                .param("user", operator.id())
                .query(Long.class)
                .single();
    }

    private BigDecimal balance() {
        return jdbc.sql("SELECT quantity FROM inventory_balances WHERE product_id = :id")
                .param("id", productId)
                .query(BigDecimal.class)
                .single();
    }

    private long movements() {
        return jdbc.sql("SELECT count(*) FROM stock_movements WHERE product_id = :id")
                .param("id", productId)
                .query(Long.class)
                .single();
    }
}
