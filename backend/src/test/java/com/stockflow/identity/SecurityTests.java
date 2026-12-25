package com.stockflow.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SecurityTests {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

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
    void shouldDocumentBasicAuthAsGlobalSecurity() {
        var docs = mvc.get().uri("/v3/api-docs").exchange();

        assertThat(docs).bodyJson().extractingPath("$.components.securitySchemes.basicAuth.type").isEqualTo("http");
        assertThat(docs).bodyJson().extractingPath("$.components.securitySchemes.basicAuth.scheme").isEqualTo("basic");
        assertThat(docs).bodyJson().hasPath("$.security[0].basicAuth");
        assertThat(docs).bodyJson().hasPath("$.paths['/api/v1/products'].post.responses['201']");
        assertThat(docs).bodyJson().doesNotHavePath("$.paths['/api/v1/products'].post.responses['200']");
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
    void shouldRejectWrongPassword() {
        var user = users.operator();

        var result = mvc.get().uri("/api/v1/inventory").with(httpBasic(user.email(), "senha-errada")).exchange();

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldRejectInactiveUser() {
        var user = users.inactive();

        var result = mvc.get().uri("/api/v1/inventory").with(basic(user)).exchange();

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/unauthorized");
    }

    @Test
    void shouldAuthenticateActiveUserWithValidCredentials() {
        var user = users.operator();

        var status = mvc.get().uri("/api/v1/inventory").with(basic(user)).exchange().getResponse().getStatus();

        assertThat(status).isNotIn(401, 403);
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("allOperations")
    void shouldRequireAuthenticationOnEveryOperation(HttpMethod method, String uri) {
        assertThat(mvc.method(method).uri(uri)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    static Stream<Arguments> allOperations() {
        return Stream.of(
                Arguments.of(HttpMethod.POST, "/api/v1/products"),
                Arguments.of(HttpMethod.GET, "/api/v1/products/1"),
                Arguments.of(HttpMethod.PATCH, "/api/v1/products/1/status"),
                Arguments.of(HttpMethod.POST, "/api/v1/stock-movements/inbound"),
                Arguments.of(HttpMethod.POST, "/api/v1/stock-movements/outbound"),
                Arguments.of(HttpMethod.POST, "/api/v1/stock-movements/adjustments"),
                Arguments.of(HttpMethod.GET, "/api/v1/stock-movements"),
                Arguments.of(HttpMethod.GET, "/api/v1/stock-movements/1"),
                Arguments.of(HttpMethod.GET, "/api/v1/inventory"),
                Arguments.of(HttpMethod.GET, "/api/v1/inventory/1"));
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("restrictedOperations")
    void shouldForbidOperatorOnRestrictedOperations(HttpMethod method, String uri) {
        var result = mvc.method(method).uri(uri).with(basic(users.operator())).exchange();

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/forbidden");
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("restrictedOperations")
    void shouldAllowManagerOnRestrictedOperations(HttpMethod method, String uri) {
        var status = mvc.method(method).uri(uri).with(basic(users.manager())).exchange().getResponse().getStatus();

        assertThat(status).isNotIn(401, 403);
    }

    static Stream<Arguments> restrictedOperations() {
        return Stream.of(
                Arguments.of(HttpMethod.POST, "/api/v1/products"),
                Arguments.of(HttpMethod.PATCH, "/api/v1/products/1/status"),
                Arguments.of(HttpMethod.POST, "/api/v1/stock-movements/adjustments"));
    }

    private static RequestPostProcessor basic(TestUser user) {
        return httpBasic(user.email(), user.password());
    }
}
