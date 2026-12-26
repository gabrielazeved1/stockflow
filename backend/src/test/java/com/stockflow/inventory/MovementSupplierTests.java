package com.stockflow.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestSuppliers;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.math.BigDecimal;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MovementSupplierTests {

    private static final String INBOUND = "/api/v1/stock-movements/inbound";
    private static final String OUTBOUND = "/api/v1/stock-movements/outbound";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private RequestPostProcessor operator;
    private RequestPostProcessor manager;

    @BeforeEach
    void setUp() {
        var users = new TestUsers(jdbc);
        operator = tokens.bearer(users.operator());
        manager = tokens.bearer(users.manager());
    }

    // entrada

    @Test
    void shouldRegisterPurchaseWithActiveSupplier() {
        var productId = createProduct();
        var supplierId = TestSuppliers.insert(jdbc, true);

        var result = post(INBOUND, purchase(productId, supplierId));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.supplierId").isEqualTo((int) supplierId);
        assertThat(result).bodyJson().extractingPath("$.supplierName").isEqualTo(nameOf(supplierId));
        assertThat(balance(productId)).isEqualByComparingTo("5");
    }

    @Test
    void shouldRejectPurchaseWithoutSupplier() {
        var productId = createProduct();

        var result = post(INBOUND, """
                {"productId": %d, "quantity": 5, "reason": "PURCHASE", "unitCost": 10}
                """.formatted(productId));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("supplierId");
        assertThat(balance(productId)).isEqualByComparingTo("0");
    }

    @Test
    void shouldRejectSupplierOnCustomerReturn() {
        var productId = createProduct();
        var supplierId = TestSuppliers.insert(jdbc, true);

        var result = post(INBOUND, """
                {"productId": %d, "quantity": 1, "reason": "CUSTOMER_RETURN", "supplierId": %d}
                """.formatted(productId, supplierId));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("supplierId");
        assertThat(balance(productId)).isEqualByComparingTo("0");
    }

    @Test
    void shouldReturnNotFoundForUnknownSupplier() {
        var productId = createProduct();

        var result = post(INBOUND, purchase(productId, Long.MAX_VALUE));

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/not-found");
        assertThat(balance(productId)).isEqualByComparingTo("0");
    }

    @Test
    void shouldRejectPurchaseFromInactiveSupplier() {
        var productId = createProduct();
        var supplierId = TestSuppliers.insert(jdbc, false);

        var result = post(INBOUND, purchase(productId, supplierId));

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/inactive-resource");
        assertThat(balance(productId)).isEqualByComparingTo("0");
        assertThat(movements(productId)).isZero();
    }

    // saída

    @Test
    void shouldRegisterReturnToSupplierWithSupplier() {
        var productId = createProduct();
        stock(productId, "5");
        var supplierId = TestSuppliers.insert(jdbc, true);

        var result = post(OUTBOUND, returnToSupplier(productId, supplierId));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.supplierId").isEqualTo((int) supplierId);
        assertThat(balance(productId)).isEqualByComparingTo("3");
    }

    @Test
    void shouldRejectReturnToSupplierWithoutSupplier() {
        var productId = createProduct();
        stock(productId, "5");

        var result = post(OUTBOUND, """
                {"productId": %d, "quantity": 2, "reason": "RETURN_TO_SUPPLIER"}
                """.formatted(productId));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("supplierId");
        assertThat(balance(productId)).isEqualByComparingTo("5");
    }

    @Test
    void shouldRejectSupplierOnSale() {
        var productId = createProduct();
        stock(productId, "5");
        var supplierId = TestSuppliers.insert(jdbc, true);

        var result = post(OUTBOUND, """
                {"productId": %d, "quantity": 1, "reason": "SALE", "supplierId": %d}
                """.formatted(productId, supplierId));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("supplierId");
        assertThat(balance(productId)).isEqualByComparingTo("5");
    }

    @Test
    void shouldRejectReturnToInactiveSupplierWithoutChangingBalance() {
        var productId = createProduct();
        stock(productId, "5");
        var supplierId = TestSuppliers.insert(jdbc, false);

        var result = post(OUTBOUND, returnToSupplier(productId, supplierId));

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/inactive-resource");
        assertThat(balance(productId)).isEqualByComparingTo("5");
    }

    // idempotência

    @Test
    void shouldReplayWithSameKeyAndSameSupplier() {
        var productId = createProduct();
        var supplierId = TestSuppliers.insert(jdbc, true);
        var key = UUID.randomUUID().toString();
        var first = post(INBOUND, purchase(productId, supplierId), key);

        var second = post(INBOUND, purchase(productId, supplierId), key);

        assertThat(first).hasStatus(HttpStatus.CREATED);
        assertThat(second).hasStatus(HttpStatus.OK);
        assertThat(second).bodyJson().extractingPath("$.id").isEqualTo(movementIdOf(productId));
        assertThat(balance(productId)).isEqualByComparingTo("5");
        assertThat(movements(productId)).isEqualTo(1);
    }

    @Test
    void shouldRejectSameKeyWithAnotherSupplier() {
        var productId = createProduct();
        var key = UUID.randomUUID().toString();
        assertThat(post(INBOUND, purchase(productId, TestSuppliers.insert(jdbc, true)), key))
                .hasStatus(HttpStatus.CREATED);

        var result = post(INBOUND, purchase(productId, TestSuppliers.insert(jdbc, true)), key);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/idempotency-key-reused");
        assertThat(movements(productId)).isEqualTo(1);
    }

    // o hash de quem não tem fornecedor não muda, então o reenvio de uma chave antiga devolve o original
    @Test
    void shouldReplayRequestWithoutSupplierWithTheSameKey() {
        var productId = createProduct();
        var key = UUID.randomUUID().toString();
        var body = "{\"productId\": %d, \"quantity\": 3, \"reason\": \"CUSTOMER_RETURN\"}".formatted(productId);
        assertThat(post(INBOUND, body, key)).hasStatus(HttpStatus.CREATED);

        var replay = post(INBOUND, body, key);

        assertThat(replay).hasStatus(HttpStatus.OK);
        assertThat(replay).bodyJson().extractingPath("$.supplierId").isNull();
        assertThat(movements(productId)).isEqualTo(1);
    }

    // histórico

    @Test
    void shouldShowSupplierInMovementHistory() {
        var productId = createProduct();
        var supplierId = TestSuppliers.insert(jdbc, true);
        assertThat(post(INBOUND, purchase(productId, supplierId))).hasStatus(HttpStatus.CREATED);
        assertThat(post(INBOUND, "{\"productId\": %d, \"quantity\": 1, \"reason\": \"CUSTOMER_RETURN\"}"
                .formatted(productId))).hasStatus(HttpStatus.CREATED);
        var purchaseId = jdbc.sql("SELECT id FROM stock_movements WHERE product_id = :p AND reason = 'PURCHASE'")
                .param("p", productId).query(Long.class).single();

        var list = mvc.get().uri("/api/v1/stock-movements?productId={p}", productId).with(manager).exchange();
        var single = mvc.get().uri("/api/v1/stock-movements/{id}", purchaseId).with(manager).exchange();

        assertThat(list).hasStatusOk();
        assertThat(list).bodyJson().extractingPath("$.content[?(@.reason=='PURCHASE')].supplierId")
                .asList().containsExactly((int) supplierId);
        assertThat(list).bodyJson().extractingPath("$.content[?(@.reason=='PURCHASE')].supplierName")
                .asList().containsExactly(nameOf(supplierId));
        assertThat(list).bodyJson().extractingPath("$.content[?(@.reason=='CUSTOMER_RETURN')].supplierId")
                .asList().containsExactly((Object) null);
        assertThat(single).bodyJson().extractingPath("$.supplierId").isEqualTo((int) supplierId);
        assertThat(single).bodyJson().extractingPath("$.supplierName").isEqualTo(nameOf(supplierId));
    }

    @Test
    void shouldKeepShowingSupplierAfterItIsDeactivated() {
        var productId = createProduct();
        var supplierId = TestSuppliers.insert(jdbc, true);
        assertThat(post(INBOUND, purchase(productId, supplierId))).hasStatus(HttpStatus.CREATED);
        jdbc.sql("UPDATE suppliers SET active = false WHERE id = :id").param("id", supplierId).update();

        var list = mvc.get().uri("/api/v1/stock-movements?productId={p}", productId).with(manager).exchange();

        assertThat(list).bodyJson().extractingPath("$.content[0].supplierId").isEqualTo((int) supplierId);
        assertThat(list).bodyJson().extractingPath("$.content[0].supplierName").isEqualTo(nameOf(supplierId));
    }

    private static String purchase(long productId, long supplierId) {
        return """
                {"productId": %d, "quantity": 5, "reason": "PURCHASE", "unitCost": 10, "supplierId": %d}
                """.formatted(productId, supplierId);
    }

    private static String returnToSupplier(long productId, long supplierId) {
        return """
                {"productId": %d, "quantity": 2, "reason": "RETURN_TO_SUPPLIER", "supplierId": %d}
                """.formatted(productId, supplierId);
    }

    private MvcTestResult post(String uri, String json) {
        return post(uri, json, UUID.randomUUID().toString());
    }

    private MvcTestResult post(String uri, String json, String key) {
        return mvc.post().uri(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", key)
                .content(json)
                .with(operator)
                .exchange();
    }

    private long createProduct() {
        var sku = "SUP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        var result = mvc.post().uri("/api/v1/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\": \"%s\", \"name\": \"Produto de fornecedor\", \"unit\": \"UN\"}".formatted(sku))
                .with(manager)
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return jdbc.sql("SELECT id FROM products WHERE sku = :sku").param("sku", sku).query(Long.class).single();
    }

    // saldo inicial por SQL: a entrada pela API agora exige fornecedor e não é o foco deste teste
    private void stock(long productId, String quantity) {
        jdbc.sql("UPDATE inventory_balances SET quantity = :q WHERE product_id = :id")
                .param("q", new BigDecimal(quantity)).param("id", productId).update();
    }

    private BigDecimal balance(long productId) {
        return jdbc.sql("SELECT quantity FROM inventory_balances WHERE product_id = :id")
                .param("id", productId).query(BigDecimal.class).single();
    }

    private long movements(long productId) {
        return jdbc.sql("SELECT count(*) FROM stock_movements WHERE product_id = :id")
                .param("id", productId).query(Long.class).single();
    }

    private int movementIdOf(long productId) {
        return jdbc.sql("SELECT id FROM stock_movements WHERE product_id = :id")
                .param("id", productId).query(Integer.class).single();
    }

    private String nameOf(long supplierId) {
        return jdbc.sql("SELECT legal_name FROM suppliers WHERE id = :id").param("id", supplierId)
                .query(String.class).single();
    }
}
