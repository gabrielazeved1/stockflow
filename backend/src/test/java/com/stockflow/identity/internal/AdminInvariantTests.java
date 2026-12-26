package com.stockflow.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.shared.BusinessRuleException;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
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

// o sistema nunca fica sem um ADMIN ativo e ninguém se desativa ou se rebaixa (RN20)
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AdminInvariantTests {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    @Autowired
    private UserService service;

    private TestUsers users;

    @BeforeEach
    void setUp() {
        // o banco é compartilhado, então cada teste parte de um sistema sem ADMIN ativo e cria os seus
        jdbc.sql("UPDATE users SET active = false WHERE role = 'ADMIN'").update();
        users = new TestUsers(jdbc);
    }

    @Test
    void shouldRejectAdminDeactivatingThemselvesEvenWithAnotherAdminActive() {
        var actor = users.admin();
        users.admin();

        var result = patchStatus(actor, actor.id(), false);

        assertBusinessRuleViolation(result);
        assertThat(isActive(actor)).isTrue();
    }

    @Test
    void shouldRejectAdminChangingTheirOwnRole() {
        var actor = users.admin();
        users.admin();

        var result = put(actor, actor.id(), "Nome", actor.email(), "MANAGER", 0);

        assertBusinessRuleViolation(result);
        assertThat(roleOf(actor)).isEqualTo("ADMIN");
    }

    @Test
    void shouldAllowAdminEditingTheirOwnNameAndEmailKeepingTheRole() {
        var actor = users.admin();

        var result = put(actor, actor.id(), "Novo Nome", "novo-" + actor.email(), "ADMIN", 0);

        assertThat(result).hasStatusOk();
    }

    @Test
    void shouldAllowAdminDeactivatingAnotherAdminWhenTwoAreActive() {
        var actor = users.admin();
        var other = users.admin();

        var result = patchStatus(actor, other.id(), false);

        assertThat(result).hasStatusOk();
        assertThat(isActive(other)).isFalse();
    }

    @Test
    void shouldAllowAdminDemotingAnotherAdminWhenTwoAreActive() {
        var actor = users.admin();
        var other = users.admin();

        var result = put(actor, other.id(), "Nome", other.email(), "OPERATOR", 0);

        assertThat(result).hasStatusOk();
        assertThat(roleOf(other)).isEqualTo("OPERATOR");
    }

    @Test
    void shouldRefuseToDeactivateTheOnlyActiveAdminWhenTheActorIsAlreadyInactive() {
        var loser = users.admin();
        var onlyActive = users.admin();
        jdbc.sql("UPDATE users SET active = false WHERE id = :id").param("id", loser.id()).update();

        assertThatThrownBy(() -> service.changeStatus(loser.id(), onlyActive.id(), false))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(isActive(onlyActive)).isTrue();
    }

    @Test
    void shouldRefuseToDemoteTheOnlyActiveAdminWhenTheActorIsAlreadyInactive() {
        var loser = users.admin();
        var onlyActive = users.admin();
        jdbc.sql("UPDATE users SET active = false WHERE id = :id").param("id", loser.id()).update();
        var request = new UpdateUserRequest("Nome", onlyActive.email(), Role.OPERATOR, 0L);

        assertThatThrownBy(() -> service.update(loser.id(), onlyActive.id(), request))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(roleOf(onlyActive)).isEqualTo("ADMIN");
    }

    private MvcTestResult patchStatus(TestUser actor, long targetId, boolean active) {
        return mvc.patch().uri("/api/v1/users/" + targetId + "/status").with(tokens.bearer(actor))
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":" + active + "}").exchange();
    }

    private MvcTestResult put(TestUser actor, long targetId, String name, String email, String role, long version) {
        return mvc.put().uri("/api/v1/users/" + targetId).with(tokens.bearer(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"%s\",\"email\":\"%s\",\"role\":\"%s\",\"version\":%d}"
                        .formatted(name, email, role, version))
                .exchange();
    }

    private static void assertBusinessRuleViolation(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/business-rule-violation");
    }

    private boolean isActive(TestUser user) {
        return jdbc.sql("SELECT active FROM users WHERE id = :id").param("id", user.id())
                .query(Boolean.class).single();
    }

    private String roleOf(TestUser user) {
        return jdbc.sql("SELECT role FROM users WHERE id = :id").param("id", user.id())
                .query(String.class).single();
    }
}
