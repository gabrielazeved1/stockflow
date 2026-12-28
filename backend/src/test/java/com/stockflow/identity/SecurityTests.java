package com.stockflow.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.util.List;
import java.util.Map;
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
import org.springframework.test.web.servlet.assertj.MockMvcTester;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SecurityTests {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private TestUsers users;

    @BeforeEach
    void setUp() {
        users = new TestUsers(jdbc);
    }

    @Test
    void shouldExposeHealthWithoutAuthentication() {
        assertThat(mvc.get().uri("/actuator/health")).hasStatusOk();
    }

    @Test
    void shouldExposeApiDocsWithoutAuthentication() {
        assertThat(mvc.get().uri("/v3/api-docs")).hasStatusOk();
    }

    @Test
    void shouldDocumentBearerAuthAsGlobalSecurity() {
        var docs = mvc.get().uri("/v3/api-docs").exchange();

        assertThat(docs).bodyJson().extractingPath("$.components.securitySchemes.bearerAuth.type").isEqualTo("http");
        assertThat(docs).bodyJson().extractingPath("$.components.securitySchemes.bearerAuth.scheme")
                .isEqualTo("bearer");
        assertThat(docs).bodyJson().extractingPath("$.components.securitySchemes.bearerAuth.bearerFormat")
                .isEqualTo("JWT");
        assertThat(docs).bodyJson().doesNotHavePath("$.components.securitySchemes.basicAuth");
        assertThat(docs).bodyJson().hasPath("$.security[0].bearerAuth");
        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/products'].post.responses['201']");
        assertThat(docs).bodyJson().doesNotHavePath("$.paths['/api/v1/products'].post.responses['200']");
    }

    @Test
    void shouldDocumentAuthAndUserEndpoints() {
        var docs = mvc.get().uri("/v3/api-docs").exchange();

        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/auth/login'].post");
        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/auth/refresh'].post");
        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/auth/logout'].post");
        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/users'].post");
        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/users'].get");
        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/users/{id}'].get");
        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/users/{id}'].put");
        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/users/{id}/status'].patch");
        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/users/me'].get");
        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/users/me/password'].put");
    }

    @ParameterizedTest
    @ValueSource(strings = {"login", "refresh"})
    void shouldDocumentPublicAuthEndpointsWithoutSecurityRequirement(String path) {
        var docs = mvc.get().uri("/v3/api-docs").exchange();

        assertThat(docs).bodyJson().extractingPath("$.paths['/api/v1/auth/" + path + "'].post.security")
                .asArray().isEmpty();
    }

    @Test
    void shouldDocumentRefreshCookieAndSetCookieHeaders() {
        var docs = mvc.get().uri("/v3/api-docs").exchange();

        assertThat(docs).bodyJson()
                .extractingPath("$.paths['/api/v1/auth/refresh'].post.parameters[?(@.name == 'refresh_token')].in")
                .asArray().containsExactly("cookie");
        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/auth/login'].post.responses['200'].headers['Set-Cookie']");
        assertThat(docs).bodyJson()
                .hasPath("$.paths['/api/v1/auth/refresh'].post.responses['200'].headers['Set-Cookie']");
        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/auth/logout'].post.responses['204'].headers['Set-Cookie']");
    }

    @Test
    void shouldNotExposePasswordFieldsInUserResponseAndRequireVersionOnUpdate() {
        var docs = mvc.get().uri("/v3/api-docs").exchange();

        assertThat(docs).bodyJson().hasPath("$.components.schemas.UserResponse.properties.email");
        assertThat(docs).bodyJson().doesNotHavePath("$.components.schemas.UserResponse.properties.password");
        assertThat(docs).bodyJson().doesNotHavePath("$.components.schemas.UserResponse.properties.passwordHash");
        assertThat(docs).bodyJson().extractingPath("$.components.schemas.UpdateUserRequest.required")
                .asArray().contains("version");
    }

    @ParameterizedTest
    @ValueSource(strings = {"inbound", "outbound", "adjustments"})
    void shouldDocumentIdempotencyOnMovementPosts(String path) {
        var docs = mvc.get().uri("/v3/api-docs").exchange();
        var post = "$.paths['/api/v1/stock-movements/" + path + "'].post";

        assertThat(docs).bodyJson().extractingPath(post + ".parameters[?(@.name == 'Idempotency-Key')].required")
                .asArray().containsExactly(true);
        assertThat(docs).bodyJson().hasPath(post + ".responses['201'].headers.Location");
        assertThat(docs).bodyJson().hasPath(post + ".responses['200'].headers['Idempotent-Replayed']");
        assertThat(docs).bodyJson().hasPath(post + ".responses.default.content['application/problem+json']");
        assertThat(docs).bodyJson().hasPath(post + ".responses['201'].content['application/json']");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/inventory", "/api/v1/stock-movements"})
    void shouldDocumentPaginationAsPageAndSizeParameters(String path) {
        var docs = mvc.get().uri("/v3/api-docs").exchange();
        var parameters = "$.paths['" + path + "'].get.parameters[*].name";

        assertThat(docs).bodyJson().extractingPath(parameters).asArray()
                .contains("page", "size")
                .doesNotContain("pageable");
    }

    @Test
    void shouldRejectApiRequestsWithoutAuthentication() {
        var result = mvc.get().uri("/api/v1/inventory").exchange();

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/unauthorized");
        assertThat(result).doesNotContainHeader(HttpHeaders.WWW_AUTHENTICATE);
    }

    @Test
    void shouldRejectInactiveUser() {
        var user = users.inactive();

        var result = mvc.get().uri("/api/v1/inventory").with(tokens.bearer(user)).exchange();

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/unauthorized");
    }

    @Test
    void shouldAuthenticateActiveUserWithValidCredentials() {
        var user = users.operator();

        var status = mvc.get().uri("/api/v1/inventory").with(tokens.bearer(user)).exchange().getResponse().getStatus();

        assertThat(status).isNotIn(401, 403);
    }

    // lista de rotas e métodos dos contratos das fases 4 e 5, conferida contra o openapi gerado (SC-007)
    @ParameterizedTest
    @ValueSource(strings = {
            "get /api/v1/categories", "post /api/v1/categories", "put /api/v1/categories/{id}",
            "patch /api/v1/categories/{id}/status",
            "get /api/v1/products", "post /api/v1/products", "put /api/v1/products/{id}",
            "patch /api/v1/products/{id}/status",
            "get /api/v1/suppliers", "post /api/v1/suppliers", "get /api/v1/suppliers/{id}",
            "put /api/v1/suppliers/{id}", "patch /api/v1/suppliers/{id}/status",
            "post /api/v1/stock-movements/inbound", "post /api/v1/stock-movements/outbound",
            "get /api/v1/audit-logs", "get /api/v1/dashboard"
    })
    void shouldDocumentEveryEndpointOfTheCatalogContract(String operation) {
        var parts = operation.split(" ");
        var docs = mvc.get().uri("/v3/api-docs").exchange();

        assertThat(docs).bodyJson().hasPath("$.paths['" + parts[1] + "']." + parts[0]);
        assertThat(docs).bodyJson().hasPath("$.paths['" + parts[1] + "']." + parts[0]
                + ".responses.default.content['application/problem+json']");
    }

    @Test
    void shouldDocumentTheDashboardParametersAndSchemas() {
        var docs = mvc.get().uri("/v3/api-docs").exchange();

        assertThat(docs).bodyJson().extractingPath("$.paths['/api/v1/dashboard'].get.parameters[*].name")
                .asArray().containsExactlyInAnyOrder("from", "to");
        for (var schema : List.of("DashboardResponse", "Period", "StockValue", "LowStock", "LowStockItem", "LatestMovement",
                "TopProduct", "SummaryRow")) {
            assertThat(docs).bodyJson().hasPath("$.components.schemas." + schema + ".properties");
        }
        assertThat(docs).bodyJson().extractingPath("$.components.schemas.DashboardResponse.properties")
                .asMap().containsOnlyKeys("period", "activeProducts", "stockValue", "lowStock", "latestMovements",
                        "topProducts", "movementSummary");
    }

    @Test
    void shouldMarkEveryDashboardFieldAsRequiredExceptTheInventoryCountSums() {
        var docs = mvc.get().uri("/v3/api-docs").exchange();
        var required = Map.of(
                "DashboardResponse", List.of("period", "activeProducts", "stockValue", "lowStock", "latestMovements",
                        "topProducts", "movementSummary"),
                "Period", List.of("from", "to"),
                "StockValue", List.of("amount", "label", "productsWithoutCost"),
                "LowStock", List.of("total", "items"),
                "LowStockItem", List.of("productId", "sku", "name", "balance", "minQuantity", "shortfall"),
                "LatestMovement", List.of("id", "productId", "sku", "productName", "type", "reason", "quantityDelta",
                        "balanceBefore", "balanceAfter", "createdBy", "createdByName", "occurredAt"),
                "TopProduct", List.of("productId", "sku", "name", "active", "movements"),
                "SummaryRow", List.of("type", "reason", "movements", "quantity"));

        required.forEach((schema, fields) -> assertThat(docs).bodyJson()
                .extractingPath("$.components.schemas." + schema + ".required").asArray()
                .as(schema).containsExactlyInAnyOrderElementsOf(fields));
    }

    @Test
    void shouldDocumentSupplierFieldsOnMovementAndAuditLogShape() {
        var docs = mvc.get().uri("/v3/api-docs").exchange();

        assertThat(docs).bodyJson().hasPath("$.components.schemas.MovementResponse.properties.supplierId");
        assertThat(docs).bodyJson().hasPath("$.components.schemas.MovementResponse.properties.supplierName");
        assertThat(docs).bodyJson().hasPath("$.components.schemas.InboundRequest.properties.supplierId");
        assertThat(docs).bodyJson().hasPath("$.components.schemas.OutboundRequest.properties.supplierId");
        assertThat(docs).bodyJson().hasPath("$.components.schemas.ProductResponse.properties.version");
        assertThat(docs).bodyJson().hasPath("$.components.schemas.UpdateProductRequest.properties.version");
        assertThat(docs).bodyJson().doesNotHavePath("$.components.schemas.UpdateProductRequest.properties.sku");
        assertThat(docs).bodyJson().doesNotHavePath("$.components.schemas.UpdateProductRequest.properties.unit");
        assertThat(docs).bodyJson().hasPath("$.components.schemas.AuditLogResponse.properties.changes");
    }
}
