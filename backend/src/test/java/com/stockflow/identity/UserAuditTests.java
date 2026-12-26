package com.stockflow.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.shared.AuditEntityType;
import com.stockflow.support.TestAudit;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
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
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UserAuditTests {

    private static final String PASSWORD = "senha-longa-segura-123";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private TestAudit audit;
    private TestUsers users;
    private TestUser admin;

    @BeforeEach
    void setUp() {
        users = new TestUsers(jdbc);
        admin = users.admin();
        audit = new TestAudit(jdbc);
    }

    @Test
    void shouldRecordCreationWithoutAnyPasswordField() {
        var email = uniqueEmail();

        var result = createUser(email, "OPERATOR");

        assertThat(result).hasStatus(HttpStatus.CREATED);
        var rows = audit.rowsOf(AuditEntityType.USER, idOf(email));
        assertThat(rows).hasSize(1);
        var row = rows.getFirst();
        assertThat(row.action()).isEqualTo("CREATED");
        assertThat(row.actorId()).isEqualTo(admin.id());
        assertThat(row.changes().path("name").path("to").asString()).isEqualTo("Fulano");
        assertThat(row.changes().path("email").path("to").asString()).isEqualTo(email);
        assertThat(row.changes().path("role").path("to").asString()).isEqualTo("OPERATOR");
        assertThat(row.changes().path("active").path("to").asBoolean()).isTrue();
        assertThat(row.changes().propertyNames()).containsExactlyInAnyOrder("name", "email", "role", "active");
    }

    @Test
    void shouldRecordOnlyTheRoleWhenTheRoleChanges() {
        var email = uniqueEmail();
        createUser(email, "OPERATOR");
        var id = idOf(email);

        var result = update(id, "Fulano", email, "MANAGER", 0);

        assertThat(result).hasStatusOk();
        var rows = audit.rowsOf(AuditEntityType.USER, id);
        assertThat(rows).hasSize(2);
        var update = rows.getLast();
        assertThat(update.action()).isEqualTo("UPDATED");
        assertThat(update.changes().propertyNames()).containsExactly("role");
        assertThat(update.changes().path("role").path("from").asString()).isEqualTo("OPERATOR");
        assertThat(update.changes().path("role").path("to").asString()).isEqualTo("MANAGER");
    }

    @Test
    void shouldNotRecordUpdateWithoutChanges() {
        var email = uniqueEmail();
        createUser(email, "OPERATOR");
        var id = idOf(email);

        assertThat(update(id, "Fulano", email, "OPERATOR", 0)).hasStatusOk();

        assertThat(audit.rowsOf(AuditEntityType.USER, id)).hasSize(1);
    }

    @Test
    void shouldRecordDeactivationAndReactivation() {
        var email = uniqueEmail();
        createUser(email, "OPERATOR");
        var id = idOf(email);

        assertThat(status(id, false)).hasStatusOk();
        assertThat(status(id, true)).hasStatusOk();

        assertThat(audit.rowsOf(AuditEntityType.USER, id)).extracting(TestAudit.Row::action)
                .containsExactly("CREATED", "DEACTIVATED", "ACTIVATED");
    }

    @Test
    void shouldNotRecordStatusChangeThatChangesNothing() {
        var email = uniqueEmail();
        createUser(email, "OPERATOR");
        var id = idOf(email);

        assertThat(status(id, true)).hasStatusOk();

        assertThat(audit.rowsOf(AuditEntityType.USER, id)).hasSize(1);
    }

    @Test
    void shouldRecordPasswordChangeWithoutRevealingAnything() {
        var user = users.operator();

        var result = mvc.put().uri("/api/v1/users/me/password")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\": \"%s\", \"newPassword\": \"%s\"}".formatted(user.password(), PASSWORD))
                .with(tokens.bearer(user))
                .exchange();

        assertThat(result).hasStatus(HttpStatus.NO_CONTENT);
        var rows = audit.rowsOf(AuditEntityType.USER, user.id());
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().action()).isEqualTo("UPDATED");
        assertThat(rows.getFirst().actorId()).isEqualTo(user.id());
        assertThat(rows.getFirst().changes().propertyNames()).containsExactly("password");
        assertThat(rows.getFirst().changes().path("password").asString()).isEqualTo("changed");
    }

    @Test
    void shouldNotRecordRefusedOperations() {
        var email = uniqueEmail();
        createUser(email, "OPERATOR");
        var before = audit.countAll();

        assertThat(status(admin.id(), false)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(createUser(email, "OPERATOR")).hasStatus(HttpStatus.CONFLICT);
        assertThat(mvc.put().uri("/api/v1/users/me/password")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\": \"errada\", \"newPassword\": \"%s\"}".formatted(PASSWORD))
                .with(tokens.bearer(admin)).exchange()).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);

        assertThat(audit.countAll()).isEqualTo(before);
    }

    @Test
    void shouldNeverStoreCredentialsInAnyAuditRecord() {
        var email = uniqueEmail();
        createUser(email, "OPERATOR");
        var user = users.operator();
        mvc.put().uri("/api/v1/users/me/password")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\": \"%s\", \"newPassword\": \"%s\"}".formatted(user.password(), PASSWORD))
                .with(tokens.bearer(user)).exchange();

        var leaks = jdbc.sql("""
                SELECT count(*) FROM audit_logs
                WHERE jsonb_exists(changes, 'passwordHash') OR jsonb_exists(changes, 'tokenHash')
                   OR (jsonb_exists(changes, 'password') AND changes ->> 'password' <> 'changed')
                """).query(Long.class).single();

        assertThat(leaks).isZero();
    }

    private MvcTestResult createUser(String email, String role) {
        return mvc.post().uri("/api/v1/users")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Fulano\", \"email\": \"%s\", \"role\": \"%s\", \"password\": \"%s\"}"
                        .formatted(email, role, PASSWORD))
                .with(tokens.bearer(admin))
                .exchange();
    }

    private MvcTestResult update(long id, String name, String email, String role, long version) {
        return mvc.put().uri("/api/v1/users/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"%s\", \"email\": \"%s\", \"role\": \"%s\", \"version\": %d}"
                        .formatted(name, email, role, version))
                .with(tokens.bearer(admin))
                .exchange();
    }

    private MvcTestResult status(long id, boolean active) {
        return mvc.patch().uri("/api/v1/users/{id}/status", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": " + active + "}")
                .with(tokens.bearer(admin))
                .exchange();
    }

    private long idOf(String email) {
        return jdbc.sql("SELECT id FROM users WHERE email = :email").param("email", email)
                .query(Long.class).single();
    }

    private static String uniqueEmail() {
        return "auditoria-" + UUID.randomUUID() + "@stockflow.local";
    }
}
