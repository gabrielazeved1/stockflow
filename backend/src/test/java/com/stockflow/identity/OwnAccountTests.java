package com.stockflow.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
import jakarta.servlet.http.Cookie;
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
class OwnAccountTests {

    private static final String ME_URI = "/api/v1/users/me";
    private static final String PASSWORD_URI = "/api/v1/users/me/password";
    private static final String NEW_PASSWORD = "outra-senha-longa-456";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private TestUsers users;

    @BeforeEach
    void setUp() {
        users = new TestUsers(jdbc);
    }

    @Test
    void shouldReturnOwnDataReadFromTheDatabase() throws Exception {
        var user = users.manager();
        var token = tokens.header(user);

        var first = mvc.get().uri(ME_URI).header(HttpHeaders.AUTHORIZATION, token).exchange();
        jdbc.sql("UPDATE users SET name = 'Nome Atualizado' WHERE id = :id").param("id", user.id()).update();
        var second = mvc.get().uri(ME_URI).header(HttpHeaders.AUTHORIZATION, token).exchange();

        assertThat(first).hasStatusOk();
        assertThat(first).bodyJson().extractingPath("$.id").isEqualTo((int) user.id());
        assertThat(first).bodyJson().extractingPath("$.email").isEqualTo(user.email());
        assertThat(first).bodyJson().extractingPath("$.role").isEqualTo("MANAGER");
        assertThat(second).bodyJson().extractingPath("$.name").isEqualTo("Nome Atualizado");
        assertThat(first.getResponse().getContentAsString()).doesNotContain("bcrypt").doesNotContain("password");
    }

    @Test
    void shouldChangePasswordAndRevokeEverySession() {
        var user = users.operator();
        var refreshCookie = loginAndGetRefreshToken(user, user.password());

        var result = changePassword(user, user.password(), NEW_PASSWORD);

        assertThat(result).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(result.getResponse().getContentLength()).isZero();
        assertThat(login(user.email(), user.password())).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(login(user.email(), NEW_PASSWORD)).hasStatusOk();
        assertThat(refresh(refreshCookie)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldRejectWrongCurrentPasswordAndKeepEverythingAsItWas() {
        var user = users.operator();
        var refreshCookie = loginAndGetRefreshToken(user, user.password());

        var result = changePassword(user, "senha-atual-errada", NEW_PASSWORD);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/business-rule-violation");
        assertThat(login(user.email(), user.password())).hasStatusOk();
        assertThat(refresh(refreshCookie)).hasStatusOk();
    }

    @Test
    void shouldRejectNewPasswordOutsideTheAllowedSize() {
        var user = users.operator();

        var tooShort = changePassword(user, user.password(), "curta");
        var tooLong = changePassword(user, user.password(), "é".repeat(37));

        assertThat(tooShort).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(tooShort).bodyJson().extractingPath("$.errors[*].field").asArray().contains("newPassword");
        assertThat(tooLong).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(login(user.email(), user.password())).hasStatusOk();
    }

    @Test
    void shouldRejectBlankCurrentPassword() {
        var user = users.operator();

        var result = changePassword(user, "", NEW_PASSWORD);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.errors[*].field").asArray().contains("currentPassword");
    }

    @Test
    void shouldNotLeakPasswordsInAnyResponse() throws Exception {
        var user = users.operator();

        var wrong = changePassword(user, "senha-atual-errada", NEW_PASSWORD);
        var invalid = changePassword(user, user.password(), "curta");

        for (var result : new MvcTestResult[] {wrong, invalid}) {
            assertThat(result.getResponse().getContentAsString())
                    .doesNotContain("senha-atual-errada").doesNotContain(NEW_PASSWORD)
                    .doesNotContain(user.password()).doesNotContain("bcrypt");
        }
    }

    private MvcTestResult changePassword(TestUser user, String currentPassword, String newPassword) {
        return mvc.put().uri(PASSWORD_URI).with(tokens.bearer(user)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(currentPassword, newPassword))
                .exchange();
    }

    private MvcTestResult login(String email, String password) {
        return mvc.post().uri("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)).exchange();
    }

    private String loginAndGetRefreshToken(TestUser user, String password) {
        var cookie = login(user.email(), password).getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(cookie).isNotNull();
        return cookie.substring("refresh_token=".length(), cookie.indexOf(';'));
    }

    private MvcTestResult refresh(String refreshToken) {
        return mvc.post().uri("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", refreshToken)).exchange();
    }
}
