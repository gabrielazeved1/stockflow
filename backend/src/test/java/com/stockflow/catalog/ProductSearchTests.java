package com.stockflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProductSearchTests {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String PERFORMANCE_PREFIX = "PERF";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private RequestPostProcessor operator;

    @BeforeEach
    void setUp() {
        operator = tokens.bearer(new TestUsers(jdbc).operator());
    }

    @AfterAll
    static void removePerformanceProducts(@Autowired JdbcClient jdbc) {
        jdbc.sql("DELETE FROM products WHERE sku LIKE :prefix").param("prefix", PERFORMANCE_PREFIX + "%").update();
    }

    @Test
    void shouldFindByNamePartIgnoringCaseAndAccents() throws Exception {
        var token = token();
        insert("Açúcar" + token + " cristal", null, true);
        insert("AÇÚCAR" + token.toUpperCase() + " refinado", null, true);
        insert("Sal" + token, null, true);

        var lower = names(search("acucar" + token));
        var upper = names(search("AÇÚCAR" + token));

        assertThat(lower).containsExactlyInAnyOrder("Açúcar" + token + " cristal",
                "AÇÚCAR" + token.toUpperCase() + " refinado");
        assertThat(upper).isEqualTo(lower);
    }

    @Test
    void shouldFindByExactSkuIgnoringCase() throws Exception {
        var token = token();
        var sku = "QS-" + token.toUpperCase();
        insert("Produto sem o código no nome " + token, sku, null, true);

        assertThat(names(search(sku.toLowerCase()))).containsExactly("Produto sem o código no nome " + token);
        assertThat(names(search("qs-" + token.substring(0, 3)))).isEmpty();
    }

    @Test
    void shouldTreatLikeWildcardsAsPlainText() throws Exception {
        var token = token();
        insert("100% algodão " + token, null, true);
        insert("100x algodão " + token, null, true);
        insert("a_b" + token, null, true);
        insert("axb" + token, null, true);

        assertThat(names(search("100% algodão " + token))).containsExactly("100% algodão " + token);
        assertThat(names(search("a_b" + token))).containsExactly("a_b" + token);
    }

    @Test
    void shouldIgnoreBlankSearchText() {
        var result = mvc.get().uri("/api/v1/products?q={q}", "   ").with(operator).exchange();

        assertThat(result).hasStatusOk();
    }

    @Test
    void shouldReturnEmptyPageWhenNothingMatches() throws Exception {
        var result = search("zzz" + token());

        assertThat(result).hasStatusOk();
        assertThat(json(result).path("content").size()).isZero();
        assertThat(json(result).path("totalElements").asLong()).isZero();
    }

    @Test
    void shouldIncludeSubcategoriesWhenFilteringByRootCategory() throws Exception {
        var token = token();
        var root = insertCategory(null);
        var child = insertCategory(root);
        var other = insertCategory(null);
        insert("A-na-raiz " + token, root, true);
        insert("B-na-filha " + token, child, true);
        insert("C-em-outra " + token, other, true);

        var byRoot = names(get("q={q}&categoryId={c}", token, root));
        var byChild = names(get("q={q}&categoryId={c}", token, child));

        assertThat(byRoot).containsExactly("A-na-raiz " + token, "B-na-filha " + token);
        assertThat(byChild).containsExactly("B-na-filha " + token);
    }

    @Test
    void shouldFilterByStatusAndCombineFilters() throws Exception {
        var token = token();
        var category = insertCategory(null);
        insert("Ativo " + token, category, true);
        insert("Inativo " + token, category, false);
        insert("Ativo fora " + token, null, true);

        assertThat(names(get("q={q}&active=false", token))).containsExactly("Inativo " + token);
        assertThat(names(get("q={q}&active=true", token))).containsExactly("Ativo " + token, "Ativo fora " + token);
        assertThat(names(get("q={q}&active=true&categoryId={c}", token, category))).containsExactly("Ativo " + token);
    }

    @Test
    void shouldSortByNameAndPaginateWithTotals() throws Exception {
        var token = token();
        insert("C " + token, null, true);
        insert("A " + token, null, true);
        insert("B " + token, null, true);

        var first = json(get("q={q}&size=2&page=0", token));
        var second = json(get("q={q}&size=2&page=1", token));

        assertThat(names(first.path("content"))).containsExactly("A " + token, "B " + token);
        assertThat(names(second.path("content"))).containsExactly("C " + token);
        assertThat(first.path("totalElements").asLong()).isEqualTo(3);
        assertThat(first.path("totalPages").asInt()).isEqualTo(2);
    }

    @Test
    void shouldCapPageSizeAtOneHundred() throws Exception {
        var result = json(get("size=500"));

        assertThat(result.path("size").asInt()).isEqualTo(100);
        assertThat(result.path("content").size()).isLessThanOrEqualTo(100);
    }

    @Test
    void shouldRequireAuthentication() {
        assertThat(mvc.get().uri("/api/v1/products").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldReturnFirstPageOfTenThousandProductsInUnderOneSecond() throws Exception {
        var token = token();
        jdbc.sql("""
                INSERT INTO products (sku, name, unit)
                SELECT :prefix || :token || '-' || g, 'Produto de carga ' || :token || ' tipo ' || (g % 50), 'UN'
                FROM generate_series(1, 10000) g
                """)
                .param("prefix", PERFORMANCE_PREFIX)
                .param("token", token.toUpperCase())
                .update();
        jdbc.sql("ANALYZE products").update();
        assertThat(search("carga " + token)).hasStatusOk();

        var start = System.nanoTime();
        var result = search("carga " + token);
        var elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(result).hasStatusOk();
        assertThat(elapsed).isLessThan(Duration.ofSeconds(1));
        assertThat(json(result).path("totalElements").asLong()).isEqualTo(10000);
        assertThat(json(result).path("content").size()).isEqualTo(20);
    }

    private MvcTestResult search(String q) {
        return get("q={q}", q);
    }

    private MvcTestResult get(String query, Object... args) {
        return mvc.get().uri("/api/v1/products?" + query, args).with(operator).exchange();
    }

    private void insert(String name, Long categoryId, boolean active) {
        insert(name, "SKU-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(), categoryId, active);
    }

    private void insert(String name, String sku, Long categoryId, boolean active) {
        jdbc.sql("""
                INSERT INTO products (sku, name, unit, category_id, active)
                VALUES (:sku, :name, 'UN', :categoryId, :active)
                """)
                .param("sku", sku)
                .param("name", name)
                .param("categoryId", categoryId)
                .param("active", active)
                .update();
    }

    private Long insertCategory(Long parentId) {
        return jdbc.sql("INSERT INTO categories (name, parent_id) VALUES (:name, :parentId) RETURNING id")
                .param("name", "Cat " + UUID.randomUUID())
                .param("parentId", parentId)
                .query(Long.class)
                .single();
    }

    private static String token() {
        return UUID.randomUUID().toString().substring(0, 8).replace("-", "x").toLowerCase();
    }

    private static List<String> names(MvcTestResult result) throws Exception {
        return names(json(result).path("content"));
    }

    private static List<String> names(JsonNode array) {
        var names = new ArrayList<String>();
        array.forEach(node -> names.add(node.path("name").asString()));
        return names;
    }

    private static JsonNode json(MvcTestResult result) throws Exception {
        return MAPPER.readTree(result.getResponse().getContentAsString());
    }
}
