package com.stockflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.shared.AuditEntityType;
import com.stockflow.support.TestAudit;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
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
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CategoryAuditTests {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private TestAudit audit;
    private TestUsers.TestUser managerUser;
    private RequestPostProcessor manager;

    @BeforeEach
    void setUp() {
        managerUser = new TestUsers(jdbc).manager();
        manager = tokens.bearer(managerUser);
        audit = new TestAudit(jdbc);
    }

    @Test
    void shouldRecordCreationWithActorAndInitialValues() {
        var name = uniqueName();
        var rootId = createdId(uniqueName(), null);

        assertThat(post("{\"name\": \"" + name + "\", \"parentId\": " + rootId + "}")).hasStatus(HttpStatus.CREATED);

        var rows = audit.rowsOf(AuditEntityType.CATEGORY, idOf(name));
        assertThat(rows).hasSize(1);
        var row = rows.getFirst();
        assertThat(row.action()).isEqualTo("CREATED");
        assertThat(row.actorId()).isEqualTo(managerUser.id());
        assertThat(row.changes().path("name").path("to").asString()).isEqualTo(name);
        assertThat(row.changes().path("name").path("from").isNull()).isTrue();
        assertThat(row.changes().path("parentId").path("to").asLong()).isEqualTo(rootId);
        assertThat(row.changes().path("active").path("to").asBoolean()).isTrue();
    }

    @Test
    void shouldRecordRenameWithOnlyTheChangedField() {
        var name = uniqueName();
        var id = createdId(name, null);
        var newName = uniqueName();

        assertThat(put(id, "{\"name\": \"" + newName + "\", \"version\": 0}")).hasStatusOk();

        var rows = audit.rowsOf(AuditEntityType.CATEGORY, id);
        assertThat(rows).hasSize(2);
        var update = rows.getLast();
        assertThat(update.action()).isEqualTo("UPDATED");
        assertThat(update.changes().propertyNames()).containsExactly("name");
        assertThat(update.changes().path("name").path("from").asString()).isEqualTo(name);
        assertThat(update.changes().path("name").path("to").asString()).isEqualTo(newName);
    }

    @Test
    void shouldNotRecordUpdateWithoutChanges() {
        var name = uniqueName();
        var id = createdId(name, null);

        assertThat(put(id, "{\"name\": \"" + name + "\", \"version\": 0}")).hasStatusOk();

        assertThat(audit.rowsOf(AuditEntityType.CATEGORY, id)).hasSize(1);
    }

    @Test
    void shouldRecordDeactivationAndReactivation() {
        var id = createdId(uniqueName(), null);

        assertThat(status(id, false)).hasStatusOk();
        assertThat(status(id, true)).hasStatusOk();

        var rows = audit.rowsOf(AuditEntityType.CATEGORY, id);
        assertThat(rows).extracting(TestAudit.Row::action).containsExactly("CREATED", "DEACTIVATED", "ACTIVATED");
        assertThat(rows.get(1).changes().path("active").path("from").asBoolean()).isTrue();
        assertThat(rows.get(1).changes().path("active").path("to").asBoolean()).isFalse();
    }

    @Test
    void shouldNotRecordStatusChangeThatChangesNothing() {
        var id = createdId(uniqueName(), null);

        assertThat(status(id, true)).hasStatusOk();

        assertThat(audit.rowsOf(AuditEntityType.CATEGORY, id)).hasSize(1);
    }

    @Test
    void shouldNotRecordRefusedOperations() {
        var rootId = createdId(uniqueName(), null);
        createdId(uniqueName(), rootId);
        var before = audit.countAll();

        assertThat(status(rootId, false)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(post("{\"name\": \"   \"}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(put(rootId, "{\"name\": \"x\", \"version\": 99}")).hasStatus(HttpStatus.CONFLICT);

        assertThat(audit.countAll()).isEqualTo(before);
    }

    private MvcTestResult post(String json) {
        return mvc.post().uri("/api/v1/categories").contentType(MediaType.APPLICATION_JSON).content(json)
                .with(manager).exchange();
    }

    private MvcTestResult put(long id, String json) {
        return mvc.put().uri("/api/v1/categories/{id}", id).contentType(MediaType.APPLICATION_JSON).content(json)
                .with(manager).exchange();
    }

    private MvcTestResult status(long id, boolean active) {
        return mvc.patch().uri("/api/v1/categories/{id}/status", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": " + active + "}").with(manager).exchange();
    }

    private long createdId(String name, Long parentId) {
        var json = parentId == null ? "{\"name\": \"" + name + "\"}"
                : "{\"name\": \"" + name + "\", \"parentId\": " + parentId + "}";
        assertThat(post(json)).hasStatus(HttpStatus.CREATED);
        return idOf(name);
    }

    private long idOf(String name) {
        return jdbc.sql("SELECT id FROM categories WHERE name = :name").param("name", name)
                .query(Long.class).single();
    }

    private static String uniqueName() {
        return "Categoria " + UUID.randomUUID().toString().substring(0, 8);
    }
}
