package com.stockflow.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuditLogControllerTests {

    private static final String URI = "/api/v1/audit-logs";
    private static final Instant BASE = Instant.parse("2026-01-10T12:00:00Z");
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private TestUsers users;
    private RequestPostProcessor admin;
    private long actorId;

    @BeforeEach
    void setUp() {
        users = new TestUsers(jdbc);
        var actor = users.admin();
        actorId = actor.id();
        admin = tokens.bearer(actor);
    }

    @Test
    void shouldListNewestFirstWithinTheActorOfTheTest() throws Exception {
        var entityId = uniqueEntityId();
        var first = insert("PRODUCT", entityId, "CREATED", BASE);
        var second = insert("PRODUCT", entityId, "UPDATED", BASE.plusSeconds(10));
        var third = insert("PRODUCT", entityId, "DEACTIVATED", BASE.plusSeconds(20));

        var result = get("actorId=" + actorId);

        assertThat(result).hasStatusOk();
        assertThat(ids(result)).containsExactly(third, second, first);
        var newest = json(result).path("content").get(0);
        assertThat(newest.path("entityType").asString()).isEqualTo("PRODUCT");
        assertThat(newest.path("entityId").asLong()).isEqualTo(entityId);
        assertThat(newest.path("action").asString()).isEqualTo("DEACTIVATED");
        assertThat(newest.path("actorId").asLong()).isEqualTo(actorId);
        assertThat(newest.path("changes").path("active").path("to").asBoolean()).isFalse();
        assertThat(newest.path("occurredAt").asString()).isNotBlank();
    }

    @Test
    void shouldNameTheCurrentNameOfTheActor() throws Exception {
        var entityId = uniqueEntityId();
        insert("PRODUCT", entityId, "CREATED", BASE);
        jdbc.sql("UPDATE users SET name = 'Administradora renomeada' WHERE id = :id").param("id", actorId).update();

        var record = json(get("actorId=" + actorId + "&entityId=" + entityId)).path("content").get(0);

        assertThat(record.path("actorName").asString()).isEqualTo("Administradora renomeada");
    }

    @Test
    void shouldFilterByEntityTypeAndEntityId() throws Exception {
        var entityId = uniqueEntityId();
        var product = insert("PRODUCT", entityId, "CREATED", BASE);
        var category = insert("CATEGORY", entityId, "CREATED", BASE.plusSeconds(1));
        insert("PRODUCT", entityId + 1, "CREATED", BASE.plusSeconds(2));

        assertThat(ids(get("actorId=" + actorId + "&entityType=PRODUCT&entityId=" + entityId))).containsExactly(product);
        assertThat(ids(get("actorId=" + actorId + "&entityType=CATEGORY"))).containsExactly(category);
        assertThat(ids(get("actorId=" + actorId + "&entityId=" + entityId))).containsExactly(category, product);
    }

    @Test
    void shouldFilterByActor() throws Exception {
        var other = users.admin();
        var entityId = uniqueEntityId();
        var mine = insert("USER", entityId, "CREATED", BASE);
        var theirs = insert(other.id(), "USER", entityId, "UPDATED", BASE.plusSeconds(1));

        assertThat(ids(get("entityId=" + entityId + "&actorId=" + actorId))).containsExactly(mine);
        assertThat(ids(get("entityId=" + entityId + "&actorId=" + other.id()))).containsExactly(theirs);
    }

    @Test
    void shouldIncludeFromAndExcludeTo() throws Exception {
        var entityId = uniqueEntityId();
        insert("SUPPLIER", entityId, "CREATED", BASE.minusSeconds(1));
        var atFrom = insert("SUPPLIER", entityId, "UPDATED", BASE);
        var inside = insert("SUPPLIER", entityId, "UPDATED", BASE.plusSeconds(30));
        insert("SUPPLIER", entityId, "DEACTIVATED", BASE.plusSeconds(60));

        var result = get("entityId=" + entityId + "&entityType=SUPPLIER&from=" + BASE + "&to=" + BASE.plusSeconds(60));

        assertThat(ids(result)).containsExactly(inside, atFrom);
    }

    @Test
    void shouldCombineEveryFilter() throws Exception {
        var entityId = uniqueEntityId();
        var wanted = insert("CATEGORY", entityId, "CREATED", BASE.plusSeconds(5));
        insert("CATEGORY", entityId, "UPDATED", BASE.plusSeconds(500));
        insert("PRODUCT", entityId, "UPDATED", BASE.plusSeconds(6));

        var result = get("entityType=CATEGORY&entityId=%d&actorId=%d&from=%s&to=%s"
                .formatted(entityId, actorId, BASE, BASE.plusSeconds(100)));

        assertThat(ids(result)).containsExactly(wanted);
    }

    @Test
    void shouldCapPageSizeAtOneHundredAndPaginate() throws Exception {
        var entityId = uniqueEntityId();
        for (int i = 0; i < 3; i++) {
            insert("USER", entityId, "UPDATED", BASE.plusSeconds(i));
        }

        var capped = json(get("size=500"));
        var firstPage = json(get("entityId=" + entityId + "&size=2&page=0"));
        var secondPage = json(get("entityId=" + entityId + "&size=2&page=1"));

        assertThat(capped.path("size").asInt()).isEqualTo(100);
        assertThat(firstPage.path("content").size()).isEqualTo(2);
        assertThat(secondPage.path("content").size()).isEqualTo(1);
        assertThat(firstPage.path("totalElements").asLong()).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"entityType=ORDER", "from=ontem", "to=2026-13-45", "entityId=abc", "actorId=x"})
    void shouldRejectInvalidFilters(String query) {
        var result = get(query);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
    }

    @Test
    void shouldForbidManagerAndOperatorAndRequireAuthentication() {
        assertThat(mvc.get().uri(URI).with(tokens.bearer(users.manager())).exchange()).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri(URI).with(tokens.bearer(users.operator())).exchange()).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri(URI).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    void shouldNotExposeAnyWriteOperation(String method) {
        var result = mvc.method(HttpMethod.valueOf(method)).uri(URI).with(admin).exchange();

        assertThat(result).hasStatus(HttpStatus.METHOD_NOT_ALLOWED);
    }

    @Test
    void shouldNeverReturnCredentials() {
        var entityId = uniqueEntityId();
        insert("USER", entityId, "UPDATED", BASE);

        var body = get("entityId=" + entityId).getResponse();

        assertThat(contentOf(body)).doesNotContain("passwordHash").doesNotContain("tokenHash").doesNotContain("bcrypt");
    }

    private MvcTestResult get(String query) {
        return mvc.get().uri(URI + "?" + query).with(admin).exchange();
    }

    private long insert(String entityType, long entityId, String action, Instant occurredAt) {
        return insert(actorId, entityType, entityId, action, occurredAt);
    }

    // a data é explícita para a ordem e os limites de período serem exatos
    private long insert(long actor, String entityType, long entityId, String action, Instant occurredAt) {
        var changes = action.equals("DEACTIVATED")
                ? "{\"active\": {\"from\": true, \"to\": false}}"
                : "{\"name\": {\"from\": null, \"to\": \"x\"}}";
        return jdbc.sql("""
                INSERT INTO audit_logs (entity_type, entity_id, action, actor_id, changes, occurred_at)
                VALUES (:type, :entityId, :action, :actor, CAST(:changes AS jsonb), :occurredAt)
                RETURNING id
                """)
                .param("type", entityType)
                .param("entityId", entityId)
                .param("action", action)
                .param("actor", actor)
                .param("changes", changes)
                .param("occurredAt", OffsetDateTime.ofInstant(occurredAt, ZoneOffset.UTC))
                .query(Long.class)
                .single();
    }

    private static long uniqueEntityId() {
        return ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
    }

    private static List<Long> ids(MvcTestResult result) throws Exception {
        var ids = new ArrayList<Long>();
        json(result).path("content").forEach(node -> ids.add(node.path("id").asLong()));
        return ids;
    }

    private static JsonNode json(MvcTestResult result) throws Exception {
        return MAPPER.readTree(contentOf(result.getResponse()));
    }

    private static String contentOf(org.springframework.mock.web.MockHttpServletResponse response) {
        try {
            return response.getContentAsString();
        } catch (java.io.UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
