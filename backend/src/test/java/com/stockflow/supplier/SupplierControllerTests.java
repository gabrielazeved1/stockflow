package com.stockflow.supplier;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestSuppliers;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.util.ArrayList;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SupplierControllerTests {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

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
        manager = tokens.bearer(users.manager());
        operator = tokens.bearer(users.operator());
    }

    // cadastro

    @Test
    void shouldCreateSupplierWithOnlyLegalName() {
        var name = uniqueName();

        var result = create("{\"legalName\": \"%s\"}".formatted(name), manager);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.legalName").isEqualTo(name);
        assertThat(result).bodyJson().extractingPath("$.active").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo(0);
        assertThat(result).bodyJson().extractingPath("$.cnpj").isNull();
        assertThat(result).bodyJson().extractingPath("$.email").isNull();
        assertThat(result).bodyJson().extractingPath("$.address.city").isNull();
        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).endsWith("/api/v1/suppliers/" + idOf(name));
    }

    @Test
    void shouldStoreCnpjAndZipCodeOnlyWithDigits() {
        var name = uniqueName();

        var result = create("""
                {"legalName": "%s", "cnpj": "11.222.333/0001-81", "contactName": "Ana",
                 "email": "vendas@exemplo.com.br", "phone": "(11) 4000-1000",
                 "address": {"street": "Rua A", "number": "10", "complement": "sala 2", "district": "Centro",
                             "city": "São Paulo", "state": "sp", "zipCode": "12345-678"}}
                """.formatted(name), manager);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.cnpj").isEqualTo("11222333000181");
        assertThat(result).bodyJson().extractingPath("$.address.zipCode").isEqualTo("12345678");
        assertThat(result).bodyJson().extractingPath("$.address.state").isEqualTo("SP");
        assertThat(result).bodyJson().extractingPath("$.address.city").isEqualTo("São Paulo");
        assertThat(result).bodyJson().extractingPath("$.contactName").isEqualTo("Ana");
        assertThat(jdbc.sql("SELECT cnpj FROM suppliers WHERE legal_name = :n").param("n", name)
                .query(String.class).single()).isEqualTo("11222333000181");
    }

    @Test
    void shouldTurnBlankOptionalFieldsIntoNull() {
        var result = create("""
                {"legalName": "%s", "contactName": "   ", "cnpj": " ", "email": "", "phone": "  ",
                 "address": {"street": " ", "city": ""}}
                """.formatted(uniqueName()), manager);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.contactName").isNull();
        assertThat(result).bodyJson().extractingPath("$.cnpj").isNull();
        assertThat(result).bodyJson().extractingPath("$.email").isNull();
        assertThat(result).bodyJson().extractingPath("$.address.street").isNull();
    }

    @Test
    void shouldAcceptTwoSuppliersWithoutCnpj() {
        assertThat(create("{\"legalName\": \"%s\"}".formatted(uniqueName()), manager)).hasStatus(HttpStatus.CREATED);
        assertThat(create("{\"legalName\": \"%s\"}".formatted(uniqueName()), manager)).hasStatus(HttpStatus.CREATED);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"legalName\": \"   \"}",
            "{}",
            "{\"legalName\": \"X\", \"cnpj\": \"11222333000182\"}",
            "{\"legalName\": \"X\", \"cnpj\": \"1122233300018\"}",
            "{\"legalName\": \"X\", \"cnpj\": \"1122233300018A\"}",
            "{\"legalName\": \"X\", \"cnpj\": \"00000000000000\"}",
            "{\"legalName\": \"X\", \"email\": \"sem-arroba\"}",
            "{\"legalName\": \"X\", \"address\": {\"state\": \"XX\"}}",
            "{\"legalName\": \"X\", \"address\": {\"zipCode\": \"1234567\"}}",
            "{\"legalName\": \"X\", \"address\": {\"zipCode\": \"1234-5678\"}}",
            "{\"legalName\": \"X\", \"phone\": \"123456789012345678901234567890123\"}"
    })
    void shouldRejectInvalidSupplier(String json) {
        var result = create(json, manager);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
    }

    @Test
    void shouldRejectLegalNameOverTheLimit() {
        assertThat(create("{\"legalName\": \"%s\"}".formatted("a".repeat(150)), manager)).hasStatus(HttpStatus.CREATED);

        var result = create("{\"legalName\": \"%s\"}".formatted("a".repeat(151)), manager);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("legalName");
    }

    @Test
    void shouldRejectDuplicateCnpjEvenWithPunctuation() {
        var cnpj = TestSuppliers.randomCnpj();
        assertThat(create(withCnpj(uniqueName(), cnpj), manager)).hasStatus(HttpStatus.CREATED);

        var result = create(withCnpj(uniqueName(), punctuated(cnpj)), manager);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/duplicate-resource");
    }

    // edição

    @Test
    void shouldReplaceFieldsAndAdvanceVersion() {
        var id = createdId(uniqueName(), "\"contactName\": \"Ana\", \"phone\": \"1\"");
        var newName = uniqueName();

        var result = update(id, """
                {"legalName": "%s", "email": "novo@exemplo.com", "address": {"city": "Recife", "state": "PE"},
                 "version": 0}
                """.formatted(newName), manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.legalName").isEqualTo(newName);
        assertThat(result).bodyJson().extractingPath("$.email").isEqualTo("novo@exemplo.com");
        assertThat(result).bodyJson().extractingPath("$.address.city").isEqualTo("Recife");
        assertThat(result).bodyJson().extractingPath("$.contactName").isNull();
        assertThat(result).bodyJson().extractingPath("$.phone").isNull();
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo(1);
    }

    @Test
    void shouldKeepVersionWhenUpdateChangesNothing() {
        var name = uniqueName();
        var id = createdId(name, "\"email\": \"a@exemplo.com\"");

        var result = update(id, "{\"legalName\": \"%s\", \"email\": \"a@exemplo.com\", \"version\": 0}".formatted(name),
                manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo(0);
    }

    @Test
    void shouldRejectUpdateWithoutVersion() {
        var id = createdId(uniqueName(), "\"phone\": \"1\"");

        var result = update(id, "{\"legalName\": \"Novo\"}", manager);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("version");
    }

    @Test
    void shouldRejectUpdateWithStaleVersion() {
        var id = createdId(uniqueName(), "\"phone\": \"1\"");
        assertThat(update(id, "{\"legalName\": \"%s\", \"version\": 0}".formatted(uniqueName()), manager))
                .hasStatusOk();

        var result = update(id, "{\"legalName\": \"%s\", \"version\": 0}".formatted(uniqueName()), manager);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/concurrent-modification");
    }

    @Test
    void shouldRejectUpdateToCnpjOfAnotherSupplier() {
        var taken = TestSuppliers.randomCnpj();
        assertThat(create(withCnpj(uniqueName(), taken), manager)).hasStatus(HttpStatus.CREATED);
        var id = createdId(uniqueName(), "\"phone\": \"1\"");

        var result = update(id, withCnpjAndVersion(uniqueName(), taken, 0), manager);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/duplicate-resource");
    }

    @Test
    void shouldAcceptUpdateThatKeepsItsOwnCnpj() {
        var cnpj = TestSuppliers.randomCnpj();
        var name = uniqueName();
        assertThat(create(withCnpj(name, cnpj), manager)).hasStatus(HttpStatus.CREATED);
        var id = idOf(name);

        var result = update(id, withCnpjAndVersion(name + " Ltda", punctuated(cnpj), 0), manager);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.cnpj").isEqualTo(cnpj);
    }

    @Test
    void shouldReturnNotFoundWhenUpdatingUnknownSupplier() {
        var result = update(Long.MAX_VALUE, "{\"legalName\": \"X\", \"version\": 0}", manager);

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/not-found");
    }

    // status, consulta e listagem

    @Test
    void shouldDeactivateAndReactivateWithoutRestriction() {
        var id = createdId(uniqueName(), "\"phone\": \"1\"");

        var deactivated = changeStatus(id, "{\"active\": false}", manager);
        var reactivated = changeStatus(id, "{\"active\": true}", manager);

        assertThat(deactivated).hasStatusOk();
        assertThat(deactivated).bodyJson().extractingPath("$.active").isEqualTo(false);
        assertThat(reactivated).hasStatusOk();
        assertThat(reactivated).bodyJson().extractingPath("$.active").isEqualTo(true);
    }

    @Test
    void shouldRejectStatusChangeWithoutActiveOrForUnknownSupplier() {
        var id = createdId(uniqueName(), "\"phone\": \"1\"");

        assertThat(changeStatus(id, "{}", manager)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(changeStatus(Long.MAX_VALUE, "{\"active\": false}", manager)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void shouldReturnSupplierWithNestedAddress() {
        var id = createdId(uniqueName(), "\"address\": {\"street\": \"Rua B\", \"zipCode\": \"01001000\"}");

        var result = mvc.get().uri("/api/v1/suppliers/{id}", id).with(operator).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.address.street").isEqualTo("Rua B");
        assertThat(result).bodyJson().extractingPath("$.address.zipCode").isEqualTo("01001000");
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo(0);
    }

    @Test
    void shouldReturnNotFoundForUnknownSupplier() {
        var result = mvc.get().uri("/api/v1/suppliers/{id}", Long.MAX_VALUE).with(manager).exchange();

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void shouldListSortedByLegalNameWithPagination() throws Exception {
        var token = token();
        createdId("C " + token, "\"phone\": \"1\"");
        createdId("A " + token, "\"phone\": \"1\"");
        createdId("B " + token, "\"phone\": \"1\"");

        var first = json(list("q={q}&size=2&page=0", token));
        var second = json(list("q={q}&size=2&page=1", token));

        assertThat(names(first.path("content"))).containsExactly("A " + token, "B " + token);
        assertThat(names(second.path("content"))).containsExactly("C " + token);
        assertThat(first.path("totalElements").asLong()).isEqualTo(3);
        assertThat(first.path("totalPages").asInt()).isEqualTo(2);
    }

    @Test
    void shouldSearchLegalNameIgnoringCaseAndAccents() throws Exception {
        var token = token();
        createdId("Distribuidora Açaí " + token, "\"phone\": \"1\"");
        createdId("Outra Empresa " + token, "\"phone\": \"1\"");

        var withoutAccent = names(json(list("q={q}", "ACAI " + token)).path("content"));
        var withAccent = names(json(list("q={q}", "açaí " + token)).path("content"));

        assertThat(withoutAccent).containsExactly("Distribuidora Açaí " + token);
        assertThat(withAccent).isEqualTo(withoutAccent);
    }

    @Test
    void shouldTreatLikeWildcardsAsPlainText() throws Exception {
        var token = token();
        createdId("100% Atacado " + token, "\"phone\": \"1\"");
        createdId("100x Atacado " + token, "\"phone\": \"1\"");

        var result = names(json(list("q={q}", "100% atacado " + token)).path("content"));

        assertThat(result).containsExactly("100% Atacado " + token);
    }

    @Test
    void shouldFilterByStatus() throws Exception {
        var token = token();
        createdId("Ativo " + token, "\"phone\": \"1\"");
        var inactive = createdId("Inativo " + token, "\"phone\": \"1\"");
        assertThat(changeStatus(inactive, "{\"active\": false}", manager)).hasStatusOk();

        assertThat(names(json(list("q={q}&active=false", token)).path("content"))).containsExactly("Inativo " + token);
        assertThat(names(json(list("q={q}&active=true", token)).path("content"))).containsExactly("Ativo " + token);
        assertThat(names(json(list("q={q}", token)).path("content"))).hasSize(2);
    }

    @Test
    void shouldCapPageSizeAtOneHundred() throws Exception {
        var result = json(list("size=500"));

        assertThat(result.path("size").asInt()).isEqualTo(100);
    }

    // perfis

    @Test
    void shouldForbidOperatorFromWriting() {
        var id = createdId(uniqueName(), "\"phone\": \"1\"");

        assertThat(create("{\"legalName\": \"X\"}", operator)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(update(id, "{\"legalName\": \"X\", \"version\": 0}", operator)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(changeStatus(id, "{\"active\": false}", operator)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri("/api/v1/suppliers").with(operator).exchange()).hasStatusOk();
    }

    @Test
    void shouldRequireAuthentication() {
        assertThat(mvc.get().uri("/api/v1/suppliers").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/api/v1/suppliers/1").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.post().uri("/api/v1/suppliers").contentType(MediaType.APPLICATION_JSON).content("{}")
                .exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private MvcTestResult create(String json, RequestPostProcessor user) {
        return mvc.post().uri("/api/v1/suppliers").contentType(MediaType.APPLICATION_JSON).content(json)
                .with(user).exchange();
    }

    private MvcTestResult update(long id, String json, RequestPostProcessor user) {
        return mvc.put().uri("/api/v1/suppliers/{id}", id).contentType(MediaType.APPLICATION_JSON).content(json)
                .with(user).exchange();
    }

    private MvcTestResult changeStatus(long id, String json, RequestPostProcessor user) {
        return mvc.patch().uri("/api/v1/suppliers/{id}/status", id).contentType(MediaType.APPLICATION_JSON)
                .content(json).with(user).exchange();
    }

    private MvcTestResult list(String query, Object... args) {
        return mvc.get().uri("/api/v1/suppliers?" + query, args).with(operator).exchange();
    }

    private long createdId(String legalName, String extraFields) {
        assertThat(create("{\"legalName\": \"%s\", %s}".formatted(legalName, extraFields), manager))
                .hasStatus(HttpStatus.CREATED);
        return idOf(legalName);
    }

    private long idOf(String legalName) {
        return jdbc.sql("SELECT id FROM suppliers WHERE legal_name = :name").param("name", legalName)
                .query(Long.class).single();
    }

    private static String withCnpj(String legalName, String cnpj) {
        return "{\"legalName\": \"%s\", \"cnpj\": \"%s\"}".formatted(legalName, cnpj);
    }

    private static String withCnpjAndVersion(String legalName, String cnpj, long version) {
        return "{\"legalName\": \"%s\", \"cnpj\": \"%s\", \"version\": %d}".formatted(legalName, cnpj, version);
    }

    private static String punctuated(String cnpj) {
        return "%s.%s.%s/%s-%s".formatted(cnpj.substring(0, 2), cnpj.substring(2, 5), cnpj.substring(5, 8),
                cnpj.substring(8, 12), cnpj.substring(12));
    }

    private static String uniqueName() {
        return "Fornecedor " + UUID.randomUUID();
    }

    private static String token() {
        return UUID.randomUUID().toString().substring(0, 8).replace("-", "x").toLowerCase();
    }

    private static List<String> names(JsonNode array) {
        var names = new ArrayList<String>();
        array.forEach(node -> names.add(node.path("legalName").asString()));
        return names;
    }

    private static JsonNode json(MvcTestResult result) throws Exception {
        return MAPPER.readTree(result.getResponse().getContentAsString());
    }
}
