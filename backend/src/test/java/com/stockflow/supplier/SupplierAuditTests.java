package com.stockflow.supplier;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.shared.AuditEntityType;
import com.stockflow.support.TestAudit;
import com.stockflow.support.TestSuppliers;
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
class SupplierAuditTests {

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
    void shouldRecordCreationWithNonNullFieldsAndDigitsOnlyCnpj() {
        var name = uniqueName();
        var cnpj = TestSuppliers.randomCnpj();

        assertThat(post("""
                {"legalName": "%s", "cnpj": "%s.%s.%s/%s-%s", "email": "a@exemplo.com",
                 "address": {"city": "Natal", "state": "rn", "zipCode": "59000-000"}}
                """.formatted(name, cnpj.substring(0, 2), cnpj.substring(2, 5), cnpj.substring(5, 8),
                cnpj.substring(8, 12), cnpj.substring(12)))).hasStatus(HttpStatus.CREATED);

        var rows = audit.rowsOf(AuditEntityType.SUPPLIER, idOf(name));
        assertThat(rows).hasSize(1);
        var row = rows.getFirst();
        assertThat(row.action()).isEqualTo("CREATED");
        assertThat(row.actorId()).isEqualTo(managerUser.id());
        assertThat(row.changes().path("legalName").path("to").asString()).isEqualTo(name);
        assertThat(row.changes().path("cnpj").path("to").asString()).isEqualTo(cnpj);
        assertThat(row.changes().path("state").path("to").asString()).isEqualTo("RN");
        assertThat(row.changes().path("zipCode").path("to").asString()).isEqualTo("59000000");
        assertThat(row.changes().path("active").path("to").asBoolean()).isTrue();
        assertThat(row.changes().has("phone")).isFalse();
    }

    @Test
    void shouldRecordOnlyTheChangedFieldOnUpdate() {
        var name = uniqueName();
        var id = createdId(name, "\"email\": \"a@exemplo.com\", \"phone\": \"1\"");

        assertThat(put(id, "{\"legalName\": \"%s\", \"email\": \"b@exemplo.com\", \"phone\": \"1\", \"version\": 0}"
                .formatted(name))).hasStatusOk();

        var rows = audit.rowsOf(AuditEntityType.SUPPLIER, id);
        assertThat(rows).hasSize(2);
        var update = rows.getLast();
        assertThat(update.action()).isEqualTo("UPDATED");
        assertThat(update.changes().propertyNames()).containsExactly("email");
        assertThat(update.changes().path("email").path("from").asString()).isEqualTo("a@exemplo.com");
        assertThat(update.changes().path("email").path("to").asString()).isEqualTo("b@exemplo.com");
    }

    @Test
    void shouldNotRecordUpdateWithoutChanges() {
        var name = uniqueName();
        var id = createdId(name, "\"phone\": \"1\"");

        assertThat(put(id, "{\"legalName\": \"%s\", \"phone\": \"1\", \"version\": 0}".formatted(name)))
                .hasStatusOk();

        assertThat(audit.rowsOf(AuditEntityType.SUPPLIER, id)).hasSize(1);
    }

    @Test
    void shouldRecordDeactivationAndReactivation() {
        var id = createdId(uniqueName(), "\"phone\": \"1\"");

        assertThat(status(id, false)).hasStatusOk();
        assertThat(status(id, true)).hasStatusOk();

        assertThat(audit.rowsOf(AuditEntityType.SUPPLIER, id)).extracting(TestAudit.Row::action)
                .containsExactly("CREATED", "DEACTIVATED", "ACTIVATED");
    }

    @Test
    void shouldNotRecordRefusedRequests() {
        var cnpj = TestSuppliers.randomCnpj();
        assertThat(post("{\"legalName\": \"%s\", \"cnpj\": \"%s\"}".formatted(uniqueName(), cnpj)))
                .hasStatus(HttpStatus.CREATED);
        var before = audit.countAll();

        assertThat(post("{\"legalName\": \"%s\", \"cnpj\": \"%s\"}".formatted(uniqueName(), cnpj)))
                .hasStatus(HttpStatus.CONFLICT);
        assertThat(post("{\"legalName\": \"   \"}")).hasStatus(HttpStatus.BAD_REQUEST);

        assertThat(audit.countAll()).isEqualTo(before);
    }

    private MvcTestResult post(String json) {
        return mvc.post().uri("/api/v1/suppliers").contentType(MediaType.APPLICATION_JSON).content(json)
                .with(manager).exchange();
    }

    private MvcTestResult put(long id, String json) {
        return mvc.put().uri("/api/v1/suppliers/{id}", id).contentType(MediaType.APPLICATION_JSON).content(json)
                .with(manager).exchange();
    }

    private MvcTestResult status(long id, boolean active) {
        return mvc.patch().uri("/api/v1/suppliers/{id}/status", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": " + active + "}").with(manager).exchange();
    }

    private long createdId(String name, String extraFields) {
        assertThat(post("{\"legalName\": \"%s\", %s}".formatted(name, extraFields))).hasStatus(HttpStatus.CREATED);
        return idOf(name);
    }

    private long idOf(String name) {
        return jdbc.sql("SELECT id FROM suppliers WHERE legal_name = :name").param("name", name)
                .query(Long.class).single();
    }

    private static String uniqueName() {
        return "Fornecedor " + UUID.randomUUID();
    }
}
