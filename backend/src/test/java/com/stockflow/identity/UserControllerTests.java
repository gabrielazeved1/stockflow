package com.stockflow.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UserControllerTests {

    private static final String USERS_URI = "/api/v1/users";
    private static final String VALID_PASSWORD = "senha-inicial-123";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private TestUsers users;
    private TestUser admin;

    @BeforeEach
    void setUp() {
        users = new TestUsers(jdbc);
        admin = users.admin();
    }

    // ---- cadastro

    @Test
    void shouldCreateActiveUserAndExposeNoPasswordData() throws Exception {
        var email = uniqueEmail();

        var result = create("Maria Souza", email, "OPERATOR", VALID_PASSWORD);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).matches(".*/api/v1/users/\\d+");
        assertThat(result).bodyJson().extractingPath("$.name").isEqualTo("Maria Souza");
        assertThat(result).bodyJson().extractingPath("$.email").isEqualTo(email);
        assertThat(result).bodyJson().extractingPath("$.role").isEqualTo("OPERATOR");
        assertThat(result).bodyJson().extractingPath("$.active").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo(0);
        assertThat(result).bodyJson().hasPath("$.id").hasPath("$.createdAt").hasPath("$.updatedAt");
        assertThat(result).bodyJson().doesNotHavePath("$.password").doesNotHavePath("$.passwordHash");
        assertThat(result.getResponse().getContentAsString()).doesNotContain(VALID_PASSWORD).doesNotContain("bcrypt");
    }

    @Test
    void shouldStoreNameAndEmailWithoutSurroundingSpaces() {
        var email = uniqueEmail();

        var result = create("  Maria Souza  ", "  " + email + "  ", "OPERATOR", VALID_PASSWORD);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.name").isEqualTo("Maria Souza");
        assertThat(result).bodyJson().extractingPath("$.email").isEqualTo(email);
    }

    @Test
    void shouldLetTheNewUserLogInWithTheInitialPassword() {
        var email = uniqueEmail();
        create("Maria Souza", email, "MANAGER", VALID_PASSWORD);

        var login = mvc.post().uri("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, VALID_PASSWORD)).exchange();

        assertThat(login).hasStatusOk();
    }

    @Test
    void shouldStoreThePasswordOnlyAsHash() {
        var email = uniqueEmail();
        create("Maria Souza", email, "OPERATOR", VALID_PASSWORD);

        var hash = jdbc.sql("SELECT password_hash FROM users WHERE email = :email").param("email", email)
                .query(String.class).single();

        assertThat(hash).startsWith("{bcrypt}").doesNotContain(VALID_PASSWORD);
    }

    @Test
    void shouldListInvalidFieldsOnCreate() {
        var result = post("{\"name\":\"\",\"email\":\"nao-e-email\",\"role\":\"OPERATOR\",\"password\":\"curta\"}");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
        assertThat(result).bodyJson().extractingPath("$.errors[*].field").asArray()
                .contains("name", "email", "password");
    }

    @Test
    void shouldRejectUnknownRole() {
        var result = post("{\"name\":\"Maria\",\"email\":\"%s\",\"role\":\"CHEFE\",\"password\":\"%s\"}"
                .formatted(uniqueEmail(), VALID_PASSWORD));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
        assertThat(result).bodyJson().extractingPath("$.errors[*].field").asArray().containsExactly("role");
    }

    @Test
    void shouldRejectMissingRole() {
        var result = post("{\"name\":\"Maria\",\"email\":\"%s\",\"password\":\"%s\"}"
                .formatted(uniqueEmail(), VALID_PASSWORD));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errors[*].field").asArray().contains("role");
    }

    @Test
    void shouldRejectTooLongNameAndEmail() {
        var longEmail = "a".repeat(250) + "@x.com";

        var result = create("n".repeat(121), longEmail, "OPERATOR", VALID_PASSWORD);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errors[*].field").asArray().contains("name", "email");
    }

    @Test
    void shouldRejectPasswordLongerThanSeventyTwoBytes() {
        var result = create("Maria", uniqueEmail(), "OPERATOR", "é".repeat(37));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errors[*].field").asArray().contains("password");
    }

    @Test
    void shouldRejectDuplicateEmailIgnoringCase() {
        var email = uniqueEmail();
        create("Maria", email, "OPERATOR", VALID_PASSWORD);

        var result = create("Outra Maria", email.toUpperCase(), "OPERATOR", VALID_PASSWORD);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/duplicate-resource");
    }

    // ---- listagem e detalhe

    @Test
    void shouldListFirstPageOfTwentyOrderedById() throws Exception {
        for (int i = 0; i < 21; i++) {
            users.operator();
        }

        var result = mvc.get().uri(USERS_URI).with(tokens.bearer(admin)).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.size").isEqualTo(20);
        assertThat(result).bodyJson().extractingPath("$.content.length()").isEqualTo(20);
        assertThat(result).bodyJson().extractingPath("$.content[*].id")
                .asInstanceOf(InstanceOfAssertFactories.list(Integer.class)).isSorted();
        assertThat(result).bodyJson().doesNotHavePath("$.content[0].password")
                .doesNotHavePath("$.content[0].passwordHash");
        assertThat(result.getResponse().getContentAsString()).doesNotContain("bcrypt");
    }

    @Test
    void shouldCapPageSizeAtOneHundred() {
        var result = mvc.get().uri(USERS_URI + "?size=500").with(tokens.bearer(admin)).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.size").isEqualTo(100);
    }

    @Test
    void shouldGetUserById() {
        var target = users.manager();

        var result = mvc.get().uri(USERS_URI + "/" + target.id()).with(tokens.bearer(admin)).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.id").isEqualTo((int) target.id());
        assertThat(result).bodyJson().extractingPath("$.email").isEqualTo(target.email());
        assertThat(result).bodyJson().extractingPath("$.role").isEqualTo("MANAGER");
        assertThat(result).bodyJson().doesNotHavePath("$.passwordHash");
    }

    @Test
    void shouldReturnNotFoundForUnknownUser() {
        var result = mvc.get().uri(USERS_URI + "/999999999").with(tokens.bearer(admin)).exchange();

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/not-found");
    }

    // ---- edição

    @Test
    void shouldUpdateUserAndBumpVersionAndUpdatedAt() {
        var target = users.operator();
        var before = updatedAt(target);

        var result = put(target.id(), "Nome Novo", target.email(), "MANAGER", 0);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.name").isEqualTo("Nome Novo");
        assertThat(result).bodyJson().extractingPath("$.role").isEqualTo("MANAGER");
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo(1);
        assertThat(updatedAt(target)).isAfter(before);
    }

    @Test
    void shouldRejectUpdateWithStaleVersion() {
        var target = users.operator();
        put(target.id(), "Primeira Edição", target.email(), "OPERATOR", 0);

        var result = put(target.id(), "Segunda Edição", target.email(), "OPERATOR", 0);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/concurrent-modification");
    }

    @Test
    void shouldRejectEmailOfAnotherUserIgnoringCase() {
        var target = users.operator();
        var other = users.operator();

        var result = put(target.id(), "Nome", other.email().toUpperCase(), "OPERATOR", 0);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/duplicate-resource");
    }

    @Test
    void shouldAllowKeepingTheOwnEmailInAnotherCase() {
        var target = users.operator();

        var result = put(target.id(), "Nome", target.email().toUpperCase(), "OPERATOR", 0);

        assertThat(result).hasStatusOk();
    }

    @Test
    void shouldRevokeRefreshTokensWhenTheRoleChanges() {
        var target = users.operator();
        loginAs(target);
        assertThat(activeRefreshTokens(target)).isEqualTo(1);

        put(target.id(), "Nome", target.email(), "MANAGER", 0);

        assertThat(activeRefreshTokens(target)).isZero();
    }

    @Test
    void shouldKeepRefreshTokensWhenOnlyNameOrEmailChange() {
        var target = users.operator();
        loginAs(target);

        put(target.id(), "Outro Nome", "novo-" + UUID.randomUUID() + "@stockflow.local", "OPERATOR", 0);

        assertThat(activeRefreshTokens(target)).isEqualTo(1);
    }

    @Test
    void shouldListInvalidFieldsOnUpdate() {
        var target = users.operator();

        var result = putRaw(target.id(), "{\"name\":\"\",\"email\":\"nao-e-email\",\"role\":\"OPERATOR\"}");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
        assertThat(result).bodyJson().extractingPath("$.errors[*].field").asArray()
                .contains("name", "email", "version");
    }

    @Test
    void shouldReturnNotFoundWhenUpdatingUnknownUser() {
        var result = put(999999999L, "Nome", uniqueEmail(), "OPERATOR", 0);

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/not-found");
    }

    // ---- status

    @Test
    void shouldDeactivateUserRevokeSessionsAndCutTheCurrentAccessToken() {
        var target = users.operator();
        loginAs(target);
        var access = tokens.header(target);
        assertThat(mvc.get().uri("/api/v1/inventory").header(HttpHeaders.AUTHORIZATION, access).exchange())
                .hasStatusOk();

        var result = patchStatus(target.id(), "{\"active\":false}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.active").isEqualTo(false);
        assertThat(activeRefreshTokens(target)).isZero();
        assertThat(mvc.get().uri("/api/v1/inventory").header(HttpHeaders.AUTHORIZATION, access).exchange())
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldReactivateUserWhoCanLogInAgainButKeepsOldSessionsRevoked() {
        var target = users.operator();
        loginAs(target);
        patchStatus(target.id(), "{\"active\":false}");

        var result = patchStatus(target.id(), "{\"active\":true}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.active").isEqualTo(true);
        assertThat(activeRefreshTokens(target)).isZero();
        loginAs(target);
        assertThat(activeRefreshTokens(target)).isEqualTo(1);
    }

    @Test
    void shouldRejectStatusWithoutActiveField() {
        var target = users.operator();

        var result = patchStatus(target.id(), "{}");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errors[*].field").asArray().contains("active");
    }

    @Test
    void shouldReturnNotFoundWhenChangingStatusOfUnknownUser() {
        var result = patchStatus(999999999L, "{\"active\":false}");

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/not-found");
    }

    // ---- helpers

    private MvcTestResult create(String name, String email, String role, String password) {
        return post("{\"name\":\"%s\",\"email\":\"%s\",\"role\":\"%s\",\"password\":\"%s\"}"
                .formatted(name, email, role, password));
    }

    private MvcTestResult post(String body) {
        return mvc.post().uri(USERS_URI).with(tokens.bearer(admin)).contentType(MediaType.APPLICATION_JSON)
                .content(body).exchange();
    }

    private MvcTestResult put(long id, String name, String email, String role, long version) {
        return putRaw(id, "{\"name\":\"%s\",\"email\":\"%s\",\"role\":\"%s\",\"version\":%d}"
                .formatted(name, email, role, version));
    }

    private MvcTestResult putRaw(long id, String body) {
        return mvc.put().uri(USERS_URI + "/" + id).with(tokens.bearer(admin)).contentType(MediaType.APPLICATION_JSON)
                .content(body).exchange();
    }

    private MvcTestResult patchStatus(long id, String body) {
        return mvc.patch().uri(USERS_URI + "/" + id + "/status").with(tokens.bearer(admin))
                .contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private void loginAs(TestUser user) {
        var login = mvc.post().uri("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(user.email(), user.password()))
                .exchange();
        assertThat(login).hasStatusOk();
    }

    private long activeRefreshTokens(TestUser user) {
        return jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE user_id = :id AND revoked_at IS NULL")
                .param("id", user.id()).query(Long.class).single();
    }

    private Instant updatedAt(TestUser user) {
        return jdbc.sql("SELECT updated_at FROM users WHERE id = :id").param("id", user.id())
                .query(OffsetDateTime.class).single().toInstant();
    }

    private static String uniqueEmail() {
        return "novo-" + UUID.randomUUID() + "@stockflow.local";
    }
}
