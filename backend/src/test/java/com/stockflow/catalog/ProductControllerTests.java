package com.stockflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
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

    @Autowired
    private TestTokens tokens;

    private RequestPostProcessor manager;
    private RequestPostProcessor operator;

    @BeforeEach
    void setUp() {
        var users = new TestUsers(jdbc);
        var managerUser = users.manager();
        var operatorUser = users.operator();
        manager = tokens.bearer(managerUser);
        operator = tokens.bearer(operatorUser);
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

    // cadastro com os campos de detalhe

    @Test
    void shouldCreateProductWithDetails() {
        var categoryId = insertCategory(null);
        var sku = uniqueSku();

        var result = create("""
                {"sku": "%s", "name": "Café Torrado", "unit": "PCT", "description": "Pacote de 500 g",
                 "categoryId": %d, "costPrice": 10, "salePrice": 15.5}
                """.formatted(sku, categoryId));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.description").isEqualTo("Pacote de 500 g");
        assertThat(result).bodyJson().extractingPath("$.categoryId").isEqualTo(categoryId.intValue());
        assertThat(result).bodyJson().extractingPath("$.costPrice").isEqualTo(10);
        assertThat(result).bodyJson().extractingPath("$.salePrice").isEqualTo(15.5);
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo(0);
    }

    @Test
    void shouldCreateProductWithoutOptionalDetails() {
        var result = create(product(uniqueSku(), "UN", "0"));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.description").isNull();
        assertThat(result).bodyJson().extractingPath("$.categoryId").isNull();
        assertThat(result).bodyJson().extractingPath("$.costPrice").isNull();
        assertThat(result).bodyJson().extractingPath("$.salePrice").isNull();
    }

    @Test
    void shouldAcceptZeroPricesAndSubcategory() {
        var rootId = insertCategory(null);
        var childId = insertCategory(rootId);

        var result = create("""
                {"sku": "%s", "name": "Produto", "unit": "UN", "categoryId": %d, "costPrice": 0, "salePrice": 0}
                """.formatted(uniqueSku(), childId));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.categoryId").isEqualTo(childId.intValue());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"costPrice\": -1",
            "\"salePrice\": -0.01",
            "\"costPrice\": 1.00005",
            "\"salePrice\": 1.00005"
    })
    void shouldRejectInvalidPriceOnCreate(String field) {
        var result = create("{\"sku\": \"%s\", \"name\": \"Produto\", \"unit\": \"UN\", %s}"
                .formatted(uniqueSku(), field));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
    }

    @Test
    void shouldRejectDescriptionOverOneThousandCharacters() {
        var result = create("{\"sku\": \"%s\", \"name\": \"Produto\", \"unit\": \"UN\", \"description\": \"%s\"}"
                .formatted(uniqueSku(), "a".repeat(1001)));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("description");
    }

    @Test
    void shouldReturnNotFoundWhenCategoryDoesNotExist() {
        var result = create("{\"sku\": \"%s\", \"name\": \"Produto\", \"unit\": \"UN\", \"categoryId\": %d}"
                .formatted(uniqueSku(), Long.MAX_VALUE));

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void shouldRejectInactiveCategoryOnCreate() {
        var categoryId = insertCategory(null);
        deactivateCategory(categoryId);

        var result = create("{\"sku\": \"%s\", \"name\": \"Produto\", \"unit\": \"UN\", \"categoryId\": %d}"
                .formatted(uniqueSku(), categoryId));

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/inactive-resource");
    }

    @Test
    void shouldReturnDetailsOnGet() {
        var categoryId = insertCategory(null);
        var id = createdId("""
                {"sku": "%s", "name": "Produto", "unit": "UN", "description": "d", "categoryId": %d,
                 "costPrice": 2, "salePrice": 3}
                """.formatted(uniqueSku(), categoryId));

        var result = mvc.get().uri("/api/v1/products/{id}", id).with(operator).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.description").isEqualTo("d");
        assertThat(result).bodyJson().extractingPath("$.categoryId").isEqualTo(categoryId.intValue());
        assertThat(result).bodyJson().extractingPath("$.salePrice").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo(0);
    }

    // edição

    @Test
    void shouldUpdateProductAndAdvanceVersion() {
        var categoryId = insertCategory(null);
        var id = createdId(product(uniqueSku(), "UN", "1"));

        var result = update(id, """
                {"name": "Novo nome", "description": "nova", "categoryId": %d, "costPrice": 4, "salePrice": 9.9,
                 "minQuantity": 3, "version": 0}
                """.formatted(categoryId), manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.name").isEqualTo("Novo nome");
        assertThat(result).bodyJson().extractingPath("$.description").isEqualTo("nova");
        assertThat(result).bodyJson().extractingPath("$.categoryId").isEqualTo(categoryId.intValue());
        assertThat(result).bodyJson().extractingPath("$.salePrice").isEqualTo(9.9);
        assertThat(result).bodyJson().extractingPath("$.minQuantity").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo(1);
    }

    @Test
    void shouldIgnoreSkuAndUnitSentInUpdate() {
        var sku = uniqueSku();
        var id = createdId(product(sku, "UN", "0"));

        var result = update(id, "{\"sku\": \"OUTRO-SKU\", \"unit\": \"KG\", \"name\": \"Mesmo produto\", \"version\": 0}",
                manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.sku").isEqualTo(sku.toUpperCase());
        assertThat(result).bodyJson().extractingPath("$.unit").isEqualTo("UN");
    }

    @Test
    void shouldClearOptionalDetailsWhenOmitted() {
        var categoryId = insertCategory(null);
        var id = createdId("""
                {"sku": "%s", "name": "Produto", "unit": "UN", "description": "d", "categoryId": %d,
                 "costPrice": 2, "salePrice": 3}
                """.formatted(uniqueSku(), categoryId));

        var result = update(id, "{\"name\": \"Produto\", \"version\": 0}", manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.description").isNull();
        assertThat(result).bodyJson().extractingPath("$.categoryId").isNull();
        assertThat(result).bodyJson().extractingPath("$.costPrice").isNull();
        assertThat(result).bodyJson().extractingPath("$.salePrice").isNull();
    }

    @Test
    void shouldTreatMissingMinQuantityAsZero() {
        var id = createdId(product(uniqueSku(), "UN", "5"));

        var result = update(id, "{\"name\": \"Produto\", \"version\": 0}", manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.minQuantity").isEqualTo(0);
    }

    @Test
    void shouldAcceptFractionalMinQuantityOnlyForFractionalUnits() {
        var kilo = createdId(product(uniqueSku(), "KG", "0"));
        var unit = createdId(product(uniqueSku(), "UN", "0"));

        assertThat(update(kilo, "{\"name\": \"Produto\", \"minQuantity\": 0.5, \"version\": 0}", manager))
                .hasStatusOk();
        var rejected = update(unit, "{\"name\": \"Produto\", \"minQuantity\": 0.5, \"version\": 0}", manager);

        assertThat(rejected).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(rejected).bodyJson().extractingPath("$.errors[0].field").isEqualTo("minQuantity");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"version\": 0}",
            "{\"name\": \"   \", \"version\": 0}",
            "{\"name\": \"Produto\"}",
            "{\"name\": \"Produto\", \"costPrice\": -1, \"version\": 0}",
            "{\"name\": \"Produto\", \"salePrice\": 1.00005, \"version\": 0}"
    })
    void shouldRejectInvalidUpdate(String json) {
        var id = createdId(product(uniqueSku(), "UN", "0"));

        var result = update(id, json, manager);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
    }

    @Test
    void shouldRejectUpdateWithStaleVersion() {
        var id = createdId(product(uniqueSku(), "UN", "0"));
        assertThat(update(id, "{\"name\": \"Primeira\", \"version\": 0}", manager)).hasStatusOk();

        var result = update(id, "{\"name\": \"Segunda\", \"version\": 0}", manager);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/concurrent-modification");
    }

    @Test
    void shouldKeepVersionWhenUpdateChangesNothing() {
        var id = createdId("{\"sku\": \"%s\", \"name\": \"Produto\", \"unit\": \"UN\", \"costPrice\": 10}"
                .formatted(uniqueSku()));

        var result = update(id, "{\"name\": \"Produto\", \"costPrice\": 10.00, \"version\": 0}", manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo(0);
    }

    @Test
    void shouldRejectUpdateToInactiveCategory() {
        var categoryId = insertCategory(null);
        deactivateCategory(categoryId);
        var id = createdId(product(uniqueSku(), "UN", "0"));

        var result = update(id, "{\"name\": \"Produto\", \"categoryId\": %d, \"version\": 0}"
                .formatted(categoryId), manager);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/inactive-resource");
    }

    @Test
    void shouldReturnNotFoundWhenUpdateUsesUnknownCategory() {
        var id = createdId(product(uniqueSku(), "UN", "0"));

        var result = update(id, "{\"name\": \"Produto\", \"categoryId\": %d, \"version\": 0}"
                .formatted(Long.MAX_VALUE), manager);

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void shouldAllowEditingInactiveProductThatKeepsItsInactiveCategory() {
        var categoryId = insertCategory(null);
        var id = createdId("{\"sku\": \"%s\", \"name\": \"Produto\", \"unit\": \"UN\", \"categoryId\": %d}"
                .formatted(uniqueSku(), categoryId));
        assertThat(changeStatus(id, false, manager)).hasStatusOk();
        deactivateCategory(categoryId);

        var result = update(id, "{\"name\": \"Renomeado\", \"categoryId\": %d, \"version\": 1}"
                .formatted(categoryId), manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.name").isEqualTo("Renomeado");
    }

    @Test
    void shouldReturnNotFoundWhenUpdatingUnknownProduct() {
        var result = update(Long.MAX_VALUE, "{\"name\": \"Produto\", \"version\": 0}", manager);

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void shouldForbidOperatorFromUpdating() {
        var id = createdId(product(uniqueSku(), "UN", "0"));

        assertThat(update(id, "{\"name\": \"Produto\", \"version\": 0}", operator)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.put().uri("/api/v1/products/{id}", id).contentType(MediaType.APPLICATION_JSON)
                .content("{}").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    // reativação com categoria

    @Test
    void shouldRejectReactivationWhileCategoryIsInactive() {
        var categoryId = insertCategory(null);
        var id = createdId("{\"sku\": \"%s\", \"name\": \"Produto\", \"unit\": \"UN\", \"categoryId\": %d}"
                .formatted(uniqueSku(), categoryId));
        assertThat(changeStatus(id, false, manager)).hasStatusOk();
        deactivateCategory(categoryId);

        var result = changeStatus(id, true, manager);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/inactive-resource");
        assertThat(isActive(id)).isFalse();
    }

    @Test
    void shouldReactivateProductWithActiveCategory() {
        var categoryId = insertCategory(null);
        var id = createdId("{\"sku\": \"%s\", \"name\": \"Produto\", \"unit\": \"UN\", \"categoryId\": %d}"
                .formatted(uniqueSku(), categoryId));
        assertThat(changeStatus(id, false, manager)).hasStatusOk();

        assertThat(changeStatus(id, true, manager)).hasStatusOk();
        assertThat(isActive(id)).isTrue();
    }

    private MvcTestResult update(long id, String json, RequestPostProcessor user) {
        return mvc.put().uri("/api/v1/products/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .with(user)
                .exchange();
    }

    private long createdId(String json) {
        var result = create(json);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        var location = result.getResponse().getHeader(HttpHeaders.LOCATION);
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    private Long insertCategory(Long parentId) {
        return jdbc.sql("INSERT INTO categories (name, parent_id) VALUES (:name, :parentId) RETURNING id")
                .param("name", "Cat " + UUID.randomUUID())
                .param("parentId", parentId)
                .query(Long.class)
                .single();
    }

    private void deactivateCategory(long id) {
        jdbc.sql("UPDATE categories SET active = false WHERE id = :id").param("id", id).update();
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
