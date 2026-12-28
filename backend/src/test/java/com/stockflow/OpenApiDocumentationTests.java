package com.stockflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.shared.ProblemType;
import com.stockflow.support.PermissionMatrix;
import com.stockflow.support.PermissionMatrix.Profile;
import com.stockflow.support.PermissionMatrix.Row;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

// cada operação do /v3/api-docs é conferida contra a matriz de permissões, e o nome do teste diz qual regra e qual operação
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class OpenApiDocumentationTests {

    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String ROLES_PREFIX = "Perfis permitidos: ";
    private static final Set<String> IDEMPOTENT_WRITES = Set.of("POST /api/v1/stock-movements/inbound",
            "POST /api/v1/stock-movements/outbound", "POST /api/v1/stock-movements/adjustments");
    private static final Pattern PROBLEM_URI = Pattern.compile("/problems/[a-z0-9-]+");
    private static final Set<String> PRIMITIVES = Set.of("string", "integer", "number", "boolean");

    private static JsonNode cachedDocs;

    private final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    @Test
    void shouldDocumentExactlyTheOperationsOfThePermissionMatrix() {
        var documented = new TreeSet<String>();
        docs().get("paths").properties().forEach(path -> path.getValue().propertyNames()
                .forEach(method -> documented.add(method.toUpperCase() + " " + path.getKey())));
        var expected = new TreeSet<>(PermissionMatrix.PUBLIC_ENDPOINTS);
        PermissionMatrix.MATRIX.forEach(row -> expected.add(row.key()));

        assertThat(documented).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("operations")
    void shouldDescribeOperationWithSummaryDescriptionAndRoles(String key) {
        var operation = operation(key);

        assertThat(operation.path("summary").asString("")).as(key + " | summary").isNotBlank();
        var description = operation.path("description").asString("");
        var rolesLine = description.lastIndexOf(ROLES_PREFIX);
        assertThat(rolesLine > 0 ? description.substring(0, rolesLine) : "").as(key + " | texto antes dos perfis").isNotBlank();
        assertThat(description.lines().reduce((first, second) -> second).orElse(""))
                .as(key + " | última linha da descrição").isEqualTo(ROLES_PREFIX + rolesText(key) + ".");
        assertThat(texts(operation.path("x-roles"))).as(key + " | x-roles").containsExactlyElementsOf(roles(key));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("operations")
    void shouldDescribeEveryParameter(String key) {
        for (var parameter : operation(key).path("parameters")) {
            var name = parameter.path("name").asString();
            assertThat(parameter.path("description").asString("")).as(key + " | descrição do parâmetro " + name).isNotBlank();
            if (name.equals("Idempotency-Key")) {
                assertThat(parameter.path("example").isMissingNode()).as(key + " | exemplo de Idempotency-Key").isFalse();
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("operations")
    void shouldGiveExamplesToEveryPrimitiveOfRequestAndSuccessResponse(String key) {
        var operation = operation(key);
        var missing = new ArrayList<String>();

        var body = operation.path("requestBody").path("content").path("application/json").path("schema");
        if (!body.isMissingNode()) {
            collectMissingExamples(body, "corpo", missing, new HashSet<>());
        }
        var successes = 0;
        for (var response : operation.path("responses").properties()) {
            if (!response.getKey().startsWith("2")) {
                continue;
            }
            successes++;
            var schema = response.getValue().path("content").propertyNames().stream().findFirst()
                    .map(media -> response.getValue().path("content").path(media).path("schema"))
                    .orElse(null);
            if (schema != null && !schema.isMissingNode()) {
                collectMissingExamples(schema, "resposta " + response.getKey(), missing, new HashSet<>());
            }
        }

        assertThat(successes).as(key + " | respostas 2xx").isPositive();
        assertThat(missing).as(key + " | propriedades sem example").isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("operations")
    void shouldDocumentErrorResponsesWithCatalogExamples(String key) {
        var operation = operation(key);
        var responses = operation.path("responses");

        for (var expected : expectedErrorCodes(key)) {
            assertThat(responses.has(expected)).as(key + " | resposta " + expected).isTrue();
        }
        for (var response : responses.properties()) {
            var code = response.getKey();
            if (code.equals("default") || Integer.parseInt(code) < 400) {
                continue;
            }
            assertThat(response.getValue().path("content").has(PROBLEM_JSON)).as(key + " | conteúdo problem+json de " + code)
                    .isTrue();
            var types = exampleTypes(response.getValue());
            assertThat(types).as(key + " | exemplos da resposta " + code).isNotEmpty();
            for (var type : types) {
                assertThat(catalogStatuses()).as(key + " | tipo " + type + " no catálogo").containsKey(type);
                assertThat(catalogStatuses().get(type)).as(key + " | status do tipo " + type + " na resposta " + code)
                        .isEqualTo(Integer.parseInt(code));
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("idempotentWrites")
    void shouldDocumentIdempotencyOfWrites(String key) {
        var operation = operation(key);

        var header = operation.path("parameters").valueStream()
                .filter(parameter -> parameter.path("name").asString().equals("Idempotency-Key"))
                .findFirst();
        assertThat(header).as(key + " | parâmetro Idempotency-Key").isPresent();
        assertThat(header.get().path("required").asBoolean(false)).as(key + " | Idempotency-Key obrigatório").isTrue();
        assertThat(operation.path("responses").path("200").path("headers").has("Idempotent-Replayed"))
                .as(key + " | 200 de reenvio com Idempotent-Replayed").isTrue();
        assertThat(exampleTypes(operation.path("responses").path("400"))).contains("/problems/missing-idempotency-key");
        assertThat(exampleTypes(operation.path("responses").path("409"))).contains("/problems/idempotency-key-reused");
    }

    @Test
    void shouldListEveryProblemTypeInTheErrorCatalog() {
        var description = docs().path("info").path("description").asString("");

        for (var type : ProblemType.values()) {
            assertThat(description).as("catálogo: " + type)
                    .contains(type.uri().toString())
                    .contains(String.valueOf(type.status().value()))
                    .contains(type.title())
                    .contains(type.defaultDetail());
        }
    }

    @Test
    void shouldNeverShowAProblemTypeOutsideTheCatalog() {
        var catalog = catalogStatuses().keySet();
        var found = PROBLEM_URI.matcher(docs().toString()).results().map(match -> match.group()).collect(Collectors.toSet());

        assertThat(found).isNotEmpty().isSubsetOf(catalog);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("operationsWithBody")
    void shouldAcceptTheDocumentedExamplesAsRequestBody(String key) throws Exception {
        var method = key.substring(0, key.indexOf(' '));
        var pattern = key.substring(key.indexOf(' ') + 1);
        var schema = operation(key).path("requestBody").path("content").path("application/json").path("schema");
        var body = json.writeValueAsString(buildExample(schema, new HashSet<>()));
        var admin = new TestUsers(jdbc).admin();

        var request = mvc.method(HttpMethod.valueOf(method))
                .uri(pattern.replaceAll("\\{[^}]+}", "999999999"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(tokens.bearer(admin));
        if (IDEMPOTENT_WRITES.contains(key)) {
            request = request.header("Idempotency-Key", UUID.randomUUID().toString());
        }
        var result = request.exchange();

        assertThat(result.getResponse().getStatus()).as(key + " corpo de exemplo %s: %s", body,
                new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8))
                .isNotIn(400, 415);
    }

    @Test
    void shouldServeTheDocumentationWithoutToken() {
        assertThat(mvc.get().uri("/v3/api-docs").exchange()).hasStatusOk();
        assertThat(mvc.get().uri("/swagger-ui.html").exchange().getResponse().getStatus()).isIn(200, 302);
    }

    @Test
    void shouldStillRequireTokenForOperations() {
        assertThat(mvc.get().uri("/api/v1/products").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    static Stream<String> operations() {
        return Stream.concat(PermissionMatrix.PUBLIC_ENDPOINTS.stream().sorted(),
                PermissionMatrix.MATRIX.stream().map(Row::key));
    }

    static Stream<String> idempotentWrites() {
        return IDEMPOTENT_WRITES.stream().sorted();
    }

    static Stream<String> operationsWithBody() {
        return operations().filter(key -> key.startsWith("POST ") || key.startsWith("PUT ")
                || key.startsWith("PATCH "));
    }

    private JsonNode docs() {
        if (cachedDocs == null) {
            var result = mvc.get().uri("/v3/api-docs").exchange();
            assertThat(result).hasStatusOk();
            cachedDocs = json.readTree(new String(result.getResponse().getContentAsByteArray(),
                    StandardCharsets.UTF_8));
        }
        return cachedDocs;
    }

    private JsonNode operation(String key) {
        var method = key.substring(0, key.indexOf(' ')).toLowerCase();
        var path = key.substring(key.indexOf(' ') + 1);
        var operation = docs().path("paths").path(path).path(method);
        assertThat(operation.isMissingNode()).as("operação %s documentada", key).isFalse();
        return operation;
    }

    private static Row row(String key) {
        return PermissionMatrix.MATRIX.stream().filter(candidate -> candidate.key().equals(key)).findFirst()
                .orElse(null);
    }

    private static boolean isPublic(String key) {
        return PermissionMatrix.PUBLIC_ENDPOINTS.contains(key);
    }

    private static List<String> roles(String key) {
        if (isPublic(key)) {
            return List.of();
        }
        return Stream.of(Profile.values()).filter(row(key)::allows).map(Profile::name).toList();
    }

    private static String rolesText(String key) {
        var roles = roles(key);
        if (roles.isEmpty()) {
            return "público";
        }
        if (roles.size() == 1) {
            return roles.getFirst();
        }
        return String.join(", ", roles.subList(0, roles.size() - 1)) + " e " + roles.getLast();
    }

    // 401 só em operação autenticada, 403 só quando a matriz nega a algum perfil, 404 com variável de caminho
    private Set<String> expectedErrorCodes(String key) {
        var operation = operation(key);
        var expected = new TreeSet<String>();
        expected.add("500");
        if (!isPublic(key)) {
            expected.add("401");
        }
        var hasInput = operation.has("requestBody") || operation.path("parameters").valueStream()
                .anyMatch(parameter -> !parameter.path("in").asString().equals("cookie"));
        if (hasInput) {
            expected.add("400");
        }
        if (key.contains("{")) {
            expected.add("404");
        }
        if (!isPublic(key) && roles(key).size() < Profile.values().length) {
            expected.add("403");
        } else {
            assertThat(operation.path("responses").has("403")).as(key + " | 403 sem perfil negado").isFalse();
        }
        return expected;
    }

    private Map<String, Integer> catalogStatuses() {
        return Stream.of(ProblemType.values())
                .collect(Collectors.toMap(type -> type.uri().toString(), type -> type.status().value()));
    }

    private static List<String> exampleTypes(JsonNode response) {
        var types = new ArrayList<String>();
        var media = response.path("content").path(PROBLEM_JSON);
        if (media.has("example")) {
            types.add(media.path("example").path("type").asString());
        }
        for (var example : media.path("examples")) {
            types.add(example.path("value").path("type").asString());
        }
        return types;
    }

    private static List<String> texts(JsonNode array) {
        return array.valueStream().map(JsonNode::asString).toList();
    }

    private JsonNode resolve(JsonNode schema) {
        if (schema.has("$ref")) {
            var name = schema.get("$ref").asString().substring("#/components/schemas/".length());
            return docs().path("components").path("schemas").path(name);
        }
        return schema;
    }

    private void collectMissingExamples(JsonNode schema, String where, List<String> missing, Set<String> visiting) {
        var ref = schema.path("$ref").asString("");
        if (!ref.isEmpty() && !visiting.add(ref)) {
            return;
        }
        var resolved = resolve(schema);
        if (resolved.has("properties")) {
            for (var property : resolved.get("properties").properties()) {
                var value = property.getValue();
                var target = resolve(value);
                var name = where + "." + property.getKey();
                var type = target.path("type").asString("");
                var hasExample = value.has("example") || target.has("example");
                if (PRIMITIVES.contains(type) && !hasExample) {
                    missing.add(name);
                } else if (type.equals("array")) {
                    var items = resolve(target.path("items"));
                    if (PRIMITIVES.contains(items.path("type").asString("")) && !hasExample
                            && !items.has("example")) {
                        missing.add(name);
                    } else if (!PRIMITIVES.contains(items.path("type").asString(""))) {
                        collectMissingExamples(target.path("items"), name + "[]", missing, visiting);
                    }
                } else if (!PRIMITIVES.contains(type)) {
                    collectMissingExamples(value, name, missing, visiting);
                }
            }
        }
        if (!ref.isEmpty()) {
            visiting.remove(ref);
        }
    }

    private JsonNode buildExample(JsonNode schema, Set<String> visiting) {
        var ref = schema.path("$ref").asString("");
        if (!ref.isEmpty() && !visiting.add(ref)) {
            return json.nullNode();
        }
        var resolved = resolve(schema);
        JsonNode built;
        if (schema.has("example")) {
            built = schema.get("example");
        } else if (resolved.has("example")) {
            built = resolved.get("example");
        } else if (resolved.has("properties")) {
            ObjectNode object = json.createObjectNode();
            resolved.get("properties").properties().forEach(property ->
                    object.set(property.getKey(), buildExample(property.getValue(), visiting)));
            built = object;
        } else if (resolved.path("type").asString("").equals("array")) {
            var array = json.createArrayNode();
            array.add(buildExample(resolved.path("items"), visiting));
            built = array;
        } else {
            built = switch (resolved.path("type").asString("")) {
                case "integer", "number" -> json.valueToTree(1);
                case "boolean" -> json.valueToTree(true);
                default -> json.valueToTree("texto");
            };
        }
        if (!ref.isEmpty()) {
            visiting.remove(ref);
        }
        return built;
    }
}
