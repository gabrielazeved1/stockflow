package com.stockflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestUsers;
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
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProductControllerTests {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    private RequestPostProcessor manager;
    private RequestPostProcessor operator;

    @BeforeEach
    void setUp() {
        var users = new TestUsers(jdbc);
        var managerUser = users.manager();
        var operatorUser = users.operator();
        manager = httpBasic(managerUser.email(), managerUser.password());
        operator = httpBasic(operatorUser.email(), operatorUser.password());
    }

    @Test
    void shouldDeactivateProductWithZeroBalance() {
        var id = createdProductId();

        var result = changeStatus(id, false, manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.active").isEqualTo(false);
        assertThat(isActive(id)).isFalse();
    }

    @Test
    void shouldRejectDeactivationWhenBalanceIsNotZero() {
        var id = createdProductId();
        var inbound = mvc.post().uri("/api/v1/stock-movements/inbound")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content("{\"productId\": %d, \"quantity\": 3, \"reason\": \"CUSTOMER_RETURN\"}".formatted(id))
                .with(operator)
                .exchange();
        assertThat(inbound).hasStatus(HttpStatus.CREATED);

        var result = changeStatus(id, false, manager);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/business-rule-violation");
        assertThat(isActive(id)).isTrue();
    }

    @Test
    void shouldReactivateProduct() {
        var id = createdProductId();
        assertThat(changeStatus(id, false, manager)).hasStatusOk();

        var result = changeStatus(id, true, manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.active").isEqualTo(true);
        assertThat(isActive(id)).isTrue();
    }

    @Test
    void shouldForbidOperatorFromChangingStatus() {
        var id = createdProductId();

        assertThat(changeStatus(id, false, operator)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(isActive(id)).isTrue();
    }

    @Test
    void shouldReturnNotFoundWhenChangingStatusOfUnknownProduct() {
        var result = changeStatus(Long.MAX_VALUE, false, manager);

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/not-found");
    }

    @Test
    void shouldRequireActiveFieldToChangeStatus() {
        var id = createdProductId();

        var result = mvc.patch().uri("/api/v1/products/{id}/status", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")
                .with(manager)
                .exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
    }

    private MvcTestResult changeStatus(long id, boolean active, RequestPostProcessor user) {
        return mvc.patch().uri("/api/v1/products/{id}/status", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": " + active + "}")
                .with(user)
                .exchange();
    }

    private long createdProductId() {
        var sku = uniqueSku();
        assertThat(create(product(sku, "UN", "0"))).hasStatus(HttpStatus.CREATED);
        return jdbc.sql("SELECT id FROM products WHERE sku = :sku")
                .param("sku", sku.toUpperCase())
                .query(Long.class)
                .single();
    }

    private boolean isActive(long id) {
        return jdbc.sql("SELECT active FROM products WHERE id = :id").param("id", id).query(Boolean.class).single();
    }

    @Test
    void shouldCreateProductWithNormalizedSku() {
        var sku = uniqueSku();

        var result = create("""
                {"sku": "  %s ", "name": "Teclado mecânico", "unit": "UN", "minQuantity": 5}
                """.formatted(sku));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.sku").isEqualTo(sku.toUpperCase());
        assertThat(result).bodyJson().extractingPath("$.active").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.unit").isEqualTo("UN");
        var id = jdbc.sql("SELECT id FROM products WHERE sku = :sku")
                .param("sku", sku.toUpperCase())
                .query(Long.class)
                .single();
        assertThat(result).bodyJson().extractingPath("$.id").isEqualTo(id.intValue());
        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).endsWith("/api/v1/products/" + id);
    }

    @Test
    void shouldRejectDuplicateSkuRegardlessOfCase() {
        var sku = uniqueSku();
        assertThat(create(product(sku.toUpperCase(), "UN", "0"))).hasStatus(HttpStatus.CREATED);

        var result = create(product(sku, "UN", "0"));

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/duplicate-resource");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"sku\": \"%s\", \"name\": \"  \", \"unit\": \"UN\"}",
            "{\"sku\": \"TEC 001\", \"name\": \"Teclado\", \"unit\": \"UN\"}",
            "{\"sku\": \"-%s\", \"name\": \"Teclado\", \"unit\": \"UN\"}",
            "{\"sku\": \"%s\", \"name\": \"Teclado\", \"unit\": \"XX\"}",
            "{\"sku\": \"%s\", \"name\": \"Teclado\", \"unit\": \"KG\", \"minQuantity\": -1}",
            "{\"sku\": \"%s\", \"name\": \"Teclado\", \"unit\": \"UN\", \"minQuantity\": 1.5}",
            "{\"name\": \"Teclado\", \"unit\": \"UN\"}"
    })
    void shouldRejectInvalidProduct(String template) {
        var result = create(template.formatted(uniqueSku()));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
    }

    @Test
    void shouldReturnProductById() {
        var sku = uniqueSku();
        var created = create(product(sku, "KG", "0.250"));
        var location = created.getResponse().getHeader(HttpHeaders.LOCATION);

        var result = mvc.get().uri(location).with(manager).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.sku").isEqualTo(sku.toUpperCase());
        assertThat(result).bodyJson().extractingPath("$.unit").isEqualTo("KG");
    }

    @Test
    void shouldReturnNotFoundForUnknownProduct() {
        var result = mvc.get().uri("/api/v1/products/{id}", Long.MAX_VALUE).with(manager).exchange();

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/not-found");
    }

    private MvcTestResult create(String json) {
        return mvc.post().uri("/api/v1/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .with(manager)
                .exchange();
    }

    private static String product(String sku, String unit, String minQuantity) {
        return """
                {"sku": "%s", "name": "Produto de teste", "unit": "%s", "minQuantity": %s}
                """.formatted(sku, unit, minQuantity);
    }

    private static String uniqueSku() {
        return "tec-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
