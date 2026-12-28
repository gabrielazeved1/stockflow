package com.stockflow.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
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
import org.springframework.test.json.JsonPathValueAssert;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InventoryControllerTests {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private RequestPostProcessor operator;
    private RequestPostProcessor manager;

    // o banco é compartilhado entre as classes de teste, o token isola os produtos de cada teste
    private String token;

    @BeforeEach
    void setUp() {
        var users = new TestUsers(jdbc);
        var op = users.operator();
        var mg = users.manager();
        operator = tokens.bearer(op);
        manager = tokens.bearer(mg);
        token = UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    }

    @Test
    void shouldReturnBalanceOfProduct() {
        var productId = createProduct(token + "-1", "Caderno " + token, "5");
        stock(productId, "3");

        var result = get("/api/v1/inventory/" + productId);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.productId").isEqualTo((int) productId);
        assertThat(result).bodyJson().extractingPath("$.sku").isEqualTo(token + "-1");
        assertThat(result).bodyJson().extractingPath("$.name").isEqualTo("Caderno " + token);
        assertThat(result).bodyJson().extractingPath("$.unit").isEqualTo("UN");
        assertNumber(result, "$.quantity", "3");
        assertNumber(result, "$.minQuantity", "5");
        assertThat(result).bodyJson().extractingPath("$.belowMinimum").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.updatedAt").asString().isNotBlank();
    }

    @Test
    void shouldReturnNotFoundForUnknownProduct() {
        var result = get("/api/v1/inventory/" + Long.MAX_VALUE);

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/not-found");
    }

    @Test
    void shouldListBalancesPagedAndOrderedBySku() {
        createProduct(token + "-C", "Lote " + token + " C", "0");
        createProduct(token + "-A", "Lote " + token + " A", "0");
        createProduct(token + "-B", "Lote " + token + " B", "0");

        var first = get("/api/v1/inventory?q=" + token.toLowerCase() + "&size=2");
        var second = get("/api/v1/inventory?q=" + token.toLowerCase() + "&size=2&page=1");

        assertThat(first).hasStatusOk();
        assertThat(first).bodyJson().extractingPath("$.content[*].sku").asArray()
                .containsExactly(token + "-A", token + "-B");
        assertThat(first).bodyJson().extractingPath("$.totalElements").isEqualTo(3);
        assertThat(first).bodyJson().extractingPath("$.totalPages").isEqualTo(2);
        assertThat(first).bodyJson().extractingPath("$.page").isEqualTo(0);
        assertThat(first).bodyJson().extractingPath("$.size").isEqualTo(2);
        assertThat(second).bodyJson().extractingPath("$.content[*].sku").asArray().containsExactly(token + "-C");
    }

    @Test
    void shouldFindByExactSkuIgnoringCase() {
        createProduct(token + "-A", "Lote " + token + " A", "0");
        createProduct(token + "-B", "Lote " + token + " B", "0");

        var result = get("/api/v1/inventory?q=" + token.toLowerCase() + "-b");

        assertThat(result).bodyJson().extractingPath("$.content[*].sku").asArray().containsExactly(token + "-B");
    }

    @Test
    void shouldFindByPartOfNameIgnoringAccents() {
        createProduct(token + "-1", "Açúcar Orgânico " + token, "0");
        createProduct(token + "-2", "Café Torrado " + token, "0");

        var result = get("/api/v1/inventory?q=acucar organico " + token.toLowerCase());

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.content[*].sku").asArray().containsExactly(token + "-1");
    }

    @Test
    void shouldTreatLikeWildcardsInQueryAsPlainText() {
        createProduct(token + "-1", "Lote " + token, "0");

        var result = get("/api/v1/inventory?q=" + token.toLowerCase() + "%25");

        assertThat(result).bodyJson().extractingPath("$.totalElements").isEqualTo(0);
    }

    @Test
    void shouldListOnlyActiveProductsBelowMinimum() {
        var below = createProduct(token + "-1", "Lote " + token + " abaixo", "5");
        stock(below, "3");
        var atMinimum = createProduct(token + "-2", "Lote " + token + " no mínimo", "5");
        stock(atMinimum, "5");
        createProduct(token + "-3", "Lote " + token + " sem mínimo", "0");
        var inactive = createProduct(token + "-4", "Lote " + token + " inativo", "5");
        jdbc.sql("UPDATE products SET active = false WHERE id = :id").param("id", inactive).update();

        var result = get("/api/v1/inventory?belowMinimum=true&q=" + token.toLowerCase());

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.content[*].sku").asArray().containsExactly(token + "-1");
    }

    @Test
    void shouldTellWhetherTheProductAcceptsMovements() {
        var active = createProduct(token + "-1", "Lote " + token + " ativo", "0");
        var inactive = createProduct(token + "-2", "Lote " + token + " inativo", "0");
        jdbc.sql("UPDATE products SET active = false WHERE id = :id").param("id", inactive).update();

        var list = get("/api/v1/inventory?q=" + token.toLowerCase());

        assertThat(list).hasStatusOk();
        assertThat(list).bodyJson().extractingPath("$.content[*].active").asArray().containsExactly(true, false);
        assertThat(get("/api/v1/inventory/" + active)).bodyJson().extractingPath("$.active").isEqualTo(true);
        assertThat(get("/api/v1/inventory/" + inactive)).bodyJson().extractingPath("$.active").isEqualTo(false);
    }

    @Test
    void shouldCapPageSizeAt100() {
        var result = get("/api/v1/inventory?size=500");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.size").isEqualTo(100);
    }

    private MvcTestResult get(String uri) {
        return mvc.get().uri(uri).with(operator).exchange();
    }

    private long createProduct(String sku, String name, String minQuantity) {
        var result = mvc.post().uri("/api/v1/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\": \"%s\", \"name\": \"%s\", \"unit\": \"UN\", \"minQuantity\": %s}"
                        .formatted(sku, name, minQuantity))
                .with(manager)
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return jdbc.sql("SELECT id FROM products WHERE sku = :sku").param("sku", sku).query(Long.class).single();
    }

    private void stock(long productId, String quantity) {
        var result = mvc.post().uri("/api/v1/stock-movements/inbound")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content("{\"productId\": %d, \"quantity\": %s, \"reason\": \"CUSTOMER_RETURN\"}"
                        .formatted(productId, quantity))
                .with(operator)
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
    }

    private static void assertNumber(MvcTestResult result, String path, String expected) {
        JsonPathValueAssert value = assertThat(result).bodyJson().extractingPath(path);
        value.asNumber().satisfies(n -> assertThat(new BigDecimal(n.toString())).isEqualByComparingTo(expected));
    }
}
