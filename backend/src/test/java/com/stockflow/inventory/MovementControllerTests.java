package com.stockflow.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.json.JsonPathValueAssert;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MovementControllerTests {

    private static final String INBOUND = "/api/v1/stock-movements/inbound";
    private static final String OUTBOUND = "/api/v1/stock-movements/outbound";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    private TestUser operator;
    private RequestPostProcessor manager;

    @BeforeEach
    void setUp() {
        var users = new TestUsers(jdbc);
        operator = users.operator();
        var managerUser = users.manager();
        manager = httpBasic(managerUser.email(), managerUser.password());
    }

    @Test
    void shouldRegisterInboundAndIncreaseBalance() {
        var productId = createProduct("UN");
        var before = Instant.now();

        var result = post(INBOUND, """
                {"productId": %d, "quantity": 20, "reason": "PURCHASE", "unitCost": 150, "notes": "NF 123"}
                """.formatted(productId));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).matches(".*/api/v1/stock-movements/\\d+");
        assertNumber(result, "$.quantityDelta", "20");
        assertNumber(result, "$.balanceBefore", "0");
        assertNumber(result, "$.balanceAfter", "20");
        assertNumber(result, "$.unitCost", "150");
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("INBOUND");
        assertThat(result).bodyJson().extractingPath("$.reason").isEqualTo("PURCHASE");
        assertThat(result).bodyJson().extractingPath("$.productId").isEqualTo((int) productId);
        assertThat(result).bodyJson().extractingPath("$.createdBy").isEqualTo((int) operator.id());
        assertThat(occurredAt(result)).isAfterOrEqualTo(before.minusSeconds(1));
        assertThat(balance(productId)).isEqualByComparingTo("20");
    }

    @Test
    void shouldIgnoreOccurredAtSentByClient() {
        var productId = createProduct("UN");

        var result = post(INBOUND, """
                {"productId": %d, "quantity": 1, "reason": "CUSTOMER_RETURN", "occurredAt": "2020-01-01T00:00:00Z"}
                """.formatted(productId));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(occurredAt(result)).isAfter(Instant.parse("2025-01-01T00:00:00Z"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"productId\": %d, \"quantity\": 5, \"reason\": \"PURCHASE\"}",
            "{\"productId\": %d, \"quantity\": 5, \"reason\": \"CUSTOMER_RETURN\", \"unitCost\": 10}",
            "{\"productId\": %d, \"quantity\": 0, \"reason\": \"CUSTOMER_RETURN\"}",
            "{\"productId\": %d, \"quantity\": -1, \"reason\": \"CUSTOMER_RETURN\"}",
            "{\"productId\": %d, \"quantity\": 1.5, \"reason\": \"CUSTOMER_RETURN\"}",
            "{\"productId\": %d, \"reason\": \"CUSTOMER_RETURN\"}"
    })
    void shouldRejectInvalidInbound(String template) {
        var productId = createProduct("UN");

        var result = post(INBOUND, template.formatted(productId));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
        assertThat(balance(productId)).isEqualByComparingTo("0");
    }

    @Test
    void shouldRejectOutboundReasonOnInbound() {
        var productId = createProduct("UN");

        var result = post(INBOUND, """
                {"productId": %d, "quantity": 1, "reason": "SALE"}
                """.formatted(productId));

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/business-rule-violation");
    }

    @Test
    void shouldReturnNotFoundForUnknownProduct() {
        var result = post(INBOUND, """
                {"productId": %d, "quantity": 1, "reason": "CUSTOMER_RETURN"}
                """.formatted(Long.MAX_VALUE));

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/not-found");
    }

    @Test
    void shouldRejectInboundForInactiveProduct() {
        var productId = createProduct("UN");
        jdbc.sql("UPDATE products SET active = false WHERE id = :id").param("id", productId).update();

        var result = post(INBOUND, """
                {"productId": %d, "quantity": 1, "reason": "CUSTOMER_RETURN"}
                """.formatted(productId));

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/inactive-resource");
    }

    @Test
    void shouldRequireIdempotencyKey() {
        var productId = createProduct("UN");

        var result = mvc.post().uri(INBOUND)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\": %d, \"quantity\": 1, \"reason\": \"CUSTOMER_RETURN\"}".formatted(productId))
                .with(basic(operator))
                .exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/missing-idempotency-key");
    }

    @Test
    void shouldRejectMalformedIdempotencyKey() {
        var productId = createProduct("UN");

        var result = post(INBOUND, "{\"productId\": %d, \"quantity\": 1, \"reason\": \"CUSTOMER_RETURN\"}"
                .formatted(productId), "chave com espaço");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
    }

    @Test
    void shouldRegisterOutboundAndDecreaseBalance() {
        var productId = createProduct("UN");
        stock(productId, "10");

        var result = post(OUTBOUND, """
                {"productId": %d, "quantity": 3, "reason": "SALE"}
                """.formatted(productId));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("OUTBOUND");
        assertNumber(result, "$.quantityDelta", "-3");
        assertNumber(result, "$.balanceBefore", "10");
        assertNumber(result, "$.balanceAfter", "7");
        assertThat(balance(productId)).isEqualByComparingTo("7");
    }

    @Test
    void shouldRejectOutboundWhenStockIsInsufficient() {
        var productId = createProduct("UN");
        stock(productId, "5");

        var result = post(OUTBOUND, """
                {"productId": %d, "quantity": 6, "reason": "SALE"}
                """.formatted(productId));

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/insufficient-stock");
        assertNumber(result, "$.available", "5");
        assertNumber(result, "$.requested", "6");
        assertThat(balance(productId)).isEqualByComparingTo("5");
        assertThat(movements(productId)).isEqualTo(1);
    }

    @Test
    void shouldAcceptReturnToSupplierWithoutSupplier() {
        var productId = createProduct("KG");
        stock(productId, "2.5");

        var result = post(OUTBOUND, """
                {"productId": %d, "quantity": 0.75, "reason": "RETURN_TO_SUPPLIER"}
                """.formatted(productId));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(balance(productId)).isEqualByComparingTo("1.75");
    }

    @Test
    void shouldRejectInboundReasonOnOutbound() {
        var productId = createProduct("UN");
        stock(productId, "5");

        var result = post(OUTBOUND, """
                {"productId": %d, "quantity": 1, "reason": "PURCHASE"}
                """.formatted(productId));

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/business-rule-violation");
        assertThat(balance(productId)).isEqualByComparingTo("5");
    }

    @Test
    void shouldRejectOutboundForInactiveProduct() {
        var productId = createProduct("UN");
        stock(productId, "5");
        jdbc.sql("UPDATE products SET active = false WHERE id = :id").param("id", productId).update();

        var result = post(OUTBOUND, """
                {"productId": %d, "quantity": 1, "reason": "SALE"}
                """.formatted(productId));

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/inactive-resource");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-2", "1.5"})
    void shouldRejectInvalidOutboundQuantity(String quantity) {
        var productId = createProduct("UN");
        stock(productId, "5");

        var result = post(OUTBOUND, """
                {"productId": %d, "quantity": %s, "reason": "SALE"}
                """.formatted(productId, quantity));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
    }

    private void stock(long productId, String quantity) {
        assertThat(post(INBOUND, """
                {"productId": %d, "quantity": %s, "reason": "CUSTOMER_RETURN"}
                """.formatted(productId, quantity))).hasStatus(HttpStatus.CREATED);
    }

    private long movements(long productId) {
        return jdbc.sql("SELECT count(*) FROM stock_movements WHERE product_id = :id")
                .param("id", productId)
                .query(Long.class)
                .single();
    }

    private MvcTestResult post(String uri, String json) {
        return post(uri, json, UUID.randomUUID().toString());
    }

    private MvcTestResult post(String uri, String json, String idempotencyKey) {
        return mvc.post().uri(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", idempotencyKey)
                .content(json)
                .with(basic(operator))
                .exchange();
    }

    private long createProduct(String unit) {
        var sku = "MOV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        var result = mvc.post().uri("/api/v1/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\": \"%s\", \"name\": \"Produto de movimentação\", \"unit\": \"%s\"}".formatted(sku, unit))
                .with(manager)
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return jdbc.sql("SELECT id FROM products WHERE sku = :sku").param("sku", sku).query(Long.class).single();
    }

    private BigDecimal balance(long productId) {
        return jdbc.sql("SELECT quantity FROM inventory_balances WHERE product_id = :id")
                .param("id", productId)
                .query(BigDecimal.class)
                .single();
    }

    // o valor precisa ser número no json, não texto (research R11)
    private static void assertNumber(MvcTestResult result, String path, String expected) {
        JsonPathValueAssert value = assertThat(result).bodyJson().extractingPath(path);
        value.asNumber().satisfies(n -> assertThat(new BigDecimal(n.toString())).isEqualByComparingTo(expected));
    }

    private static Instant occurredAt(MvcTestResult result) {
        JsonPathValueAssert value = assertThat(result).bodyJson().extractingPath("$.occurredAt");
        var text = new String[1];
        value.asString().satisfies(s -> text[0] = s);
        return Instant.parse(text[0]);
    }

    private static RequestPostProcessor basic(TestUser user) {
        return httpBasic(user.email(), user.password());
    }
}
