package com.stockflow.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.regex.Pattern;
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
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuthControllerTests {

    private static final String LOGIN_URI = "/api/v1/auth/login";
    private static final String COOKIE_NAME = "refresh_token";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private TestTokens tokens;

    private TestUsers users;

    @BeforeEach
    void setUp() {
        users = new TestUsers(jdbc);
    }

    // ---- login

    @Test
    void shouldLoginAndReturnAccessTokenWithoutRefreshTokenInBody() throws Exception {
        var user = users.operator();

        var result = login(user.email(), user.password());

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.tokenType").isEqualTo("Bearer");
        assertThat(result).bodyJson().extractingPath("$.expiresIn").isEqualTo(900);
        var accessToken = jsonField(result, "accessToken");
        assertThat(result.getResponse().getContentAsString()).doesNotContain(refreshTokenOf(result));
        var jwt = jwtDecoder.decode(accessToken);
        assertThat(jwt.getSubject()).isEqualTo(Long.toString(user.id()));
        assertThat(jwt.getId()).isNotBlank();
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofSeconds(900));
        assertThat(jwt.getClaims()).doesNotContainKeys("role", "roles", "scope", "active", "email");
    }

    @Test
    void shouldSetRefreshCookieWithSecureAttributes() throws Exception {
        var user = users.operator();

        var cookie = login(user.email(), user.password()).getResponse().getHeader(HttpHeaders.SET_COOKIE);

        assertThat(cookie).startsWith(COOKIE_NAME + "=")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Strict")
                .contains("Path=/api/v1/auth")
                .doesNotContain("Max-Age")
                .doesNotContain("Expires");
    }

    @Test
    void shouldStoreOnlyTheSha256OfTheRefreshToken() throws Exception {
        var user = users.operator();

        var token = refreshTokenOf(login(user.email(), user.password()));

        var hashes = jdbc.sql("SELECT token_hash FROM refresh_tokens WHERE user_id = :id")
                .param("id", user.id()).query(String.class).list();
        assertThat(hashes).containsExactly(RefreshTokenHash.of(token));
    }

    @Test
    void shouldLoginWithEmailInAnotherCase() throws Exception {
        var user = users.operator();

        var result = login(user.email().toUpperCase(), user.password());

        assertThat(result).hasStatusOk();
    }

    @Test
    void shouldLoginWithSpacesAroundTheEmail() {
        var user = users.operator();

        var result = login("  " + user.email() + "  ", user.password());

        assertThat(result).hasStatusOk();
    }

    @Test
    void shouldRejectLoginWithBlankFields() throws Exception {
        var result = login("", "");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
    }

    @Test
    void shouldRejectLoginWithWrongPasswordWithoutLeakingAnything() throws Exception {
        var user = users.operator();

        var result = login(user.email(), "senha-errada-mas-longa");

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/unauthorized");
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("senha-errada-mas-longa").doesNotContain("bcrypt").doesNotContain(user.email());
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @Test
    void shouldGiveIdenticalFailureForWrongPasswordUnknownEmailAndInactiveUser() throws Exception {
        var active = users.operator();
        var inactive = users.inactive();

        var wrongPassword = login(active.email(), "senha-errada-mas-longa").getResponse().getContentAsString();
        var unknownEmail = login("ninguem@stockflow.local", "qualquer-senha-longa").getResponse()
                .getContentAsString();
        var inactiveUser = login(inactive.email(), inactive.password());

        assertThat(inactiveUser).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(unknownEmail).isEqualTo(wrongPassword);
        assertThat(inactiveUser.getResponse().getContentAsString()).isEqualTo(wrongPassword);
    }

    @Test
    void shouldIgnoreInvalidAuthorizationHeaderOnLogin() throws Exception {
        var user = users.operator();

        var result = mvc.post().uri(LOGIN_URI).contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, "Bearer lixo")
                .content(loginBody(user.email(), user.password())).exchange();

        assertThat(result).hasStatusOk();
    }

    // ---- renovação

    private static final String REFRESH_URI = "/api/v1/auth/refresh";

    @Test
    void shouldRotateRefreshTokenOnRefresh() throws Exception {
        var user = users.operator();
        var first = refreshTokenOf(login(user.email(), user.password()));

        var result = refresh(first);

        assertThat(result).hasStatusOk();
        assertThat(jsonField(result, "accessToken")).isNotBlank();
        var second = refreshTokenOf(result);
        assertThat(second).isNotEqualTo(first);
        assertThat(isRevoked(first)).isTrue();
        assertThat(isRevoked(second)).isFalse();
        assertThat(refresh(first)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldIssueRotatedCookieOnlyForTheBrowserSession() {
        var user = users.operator();
        var first = refreshTokenOf(login(user.email(), user.password()));

        var cookie = refresh(first).getResponse().getHeader(HttpHeaders.SET_COOKIE);

        assertThat(cookie).startsWith(COOKIE_NAME + "=")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Strict")
                .contains("Path=/api/v1/auth")
                .doesNotContain("Max-Age")
                .doesNotContain("Expires");
    }

    @Test
    void shouldRevokeEveryTokenOfTheUserWhenARevokedOneIsReused() {
        var user = users.operator();
        var sessionA = refreshTokenOf(login(user.email(), user.password()));
        var sessionB = refreshTokenOf(login(user.email(), user.password()));
        var rotatedA = refreshTokenOf(refresh(sessionA));

        var reuse = refresh(sessionA);

        assertThat(reuse).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(reuse).bodyJson().extractingPath("$.type").isEqualTo("/problems/unauthorized");
        // lido do banco depois da resposta para provar que a revogação sobreviveu ao 401
        assertThat(activeTokens(user)).isZero();
        assertThat(refresh(sessionB)).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(refresh(rotatedA)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldRejectMissingUnknownAndExpiredCookiesWithoutRevokingOthers() throws Exception {
        var user = users.operator();
        var healthy = refreshTokenOf(login(user.email(), user.password()));
        var expired = refreshTokenOf(login(user.email(), user.password()));
        expire(expired);

        var missing = mvc.post().uri(REFRESH_URI).exchange();
        var unknown = refresh("token-que-nunca-existiu");
        var expiredResult = refresh(expired);

        assertThat(missing).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(unknown).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(expiredResult).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(unknown.getResponse().getContentAsString()).isEqualTo(missing.getResponse().getContentAsString());
        assertThat(expiredResult.getResponse().getContentAsString())
                .isEqualTo(missing.getResponse().getContentAsString());
        assertThat(isRevoked(healthy)).isFalse();
        assertThat(refresh(healthy)).hasStatusOk();
    }

    @Test
    void shouldNotRevokeOthersWhenTheReusedTokenIsAlsoExpired() {
        var user = users.operator();
        var healthy = refreshTokenOf(login(user.email(), user.password()));
        var stale = refreshTokenOf(login(user.email(), user.password()));
        refresh(stale);
        expire(stale);

        var result = refresh(stale);

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(isRevoked(healthy)).isFalse();
    }

    @Test
    void shouldRefreshEvenWhenTheAuthorizationHeaderHoldsAnExpiredAccessToken() {
        var user = users.operator();
        var token = refreshTokenOf(login(user.email(), user.password()));

        var result = mvc.post().uri(REFRESH_URI).cookie(new Cookie(COOKIE_NAME, token))
                .header(HttpHeaders.AUTHORIZATION, tokens.expiredHeader(user)).exchange();

        assertThat(result).hasStatusOk();
    }

    @Test
    void shouldRejectRefreshOfDeactivatedUser() {
        var user = users.operator();
        var token = refreshTokenOf(login(user.email(), user.password()));
        var before = jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE user_id = :id")
                .param("id", user.id()).query(Long.class).single();
        jdbc.sql("UPDATE users SET active = false WHERE id = :id").param("id", user.id()).update();

        var result = refresh(token);

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
        var after = jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE user_id = :id")
                .param("id", user.id()).query(Long.class).single();
        assertThat(after).isEqualTo(before);
    }

    // ---- logout

    private static final String LOGOUT_URI = "/api/v1/auth/logout";

    @Test
    void shouldLogoutRevokeTheCookieAndClearIt() throws Exception {
        var user = users.operator();
        var token = refreshTokenOf(login(user.email(), user.password()));

        var result = logout(user, token);

        assertThat(result).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).startsWith(COOKIE_NAME + "=")
                .contains("Max-Age=0").contains("Path=/api/v1/auth");
        assertThat(isRevoked(token)).isTrue();
        assertThat(refresh(token)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldAnswerNoContentWhenLoggingOutTwiceOrWithoutCookie() {
        var user = users.operator();
        var token = refreshTokenOf(login(user.email(), user.password()));
        logout(user, token);

        var again = logout(user, token);
        var withoutCookie = mvc.post().uri(LOGOUT_URI).header(HttpHeaders.AUTHORIZATION, tokens.header(user))
                .exchange();

        assertThat(again).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(withoutCookie).hasStatus(HttpStatus.NO_CONTENT);
    }

    @Test
    void shouldRejectLogoutWithoutAccessToken() {
        var user = users.operator();
        var token = refreshTokenOf(login(user.email(), user.password()));

        var result = mvc.post().uri(LOGOUT_URI).cookie(new Cookie(COOKIE_NAME, token)).exchange();

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(isRevoked(token)).isFalse();
    }

    @Test
    void shouldKeepOtherSessionsOfTheSameUserAfterLogout() {
        var user = users.operator();
        var phone = refreshTokenOf(login(user.email(), user.password()));
        var laptop = refreshTokenOf(login(user.email(), user.password()));

        logout(user, phone);

        assertThat(isRevoked(laptop)).isFalse();
        assertThat(refresh(laptop)).hasStatusOk();
    }

    // ---- helpers

    private MvcTestResult login(String email, String password) {
        return mvc.post().uri(LOGIN_URI).contentType(MediaType.APPLICATION_JSON)
                .content(loginBody(email, password)).exchange();
    }

    private MvcTestResult logout(TestUser user, String refreshToken) {
        return mvc.post().uri(LOGOUT_URI).cookie(new Cookie(COOKIE_NAME, refreshToken))
                .header(HttpHeaders.AUTHORIZATION, tokens.header(user)).exchange();
    }

    private MvcTestResult refresh(String refreshToken) {
        return mvc.post().uri(REFRESH_URI).cookie(new Cookie(COOKIE_NAME, refreshToken)).exchange();
    }

    private boolean isRevoked(String refreshToken) {
        return jdbc.sql("SELECT revoked_at IS NOT NULL FROM refresh_tokens WHERE token_hash = :hash")
                .param("hash", RefreshTokenHash.of(refreshToken)).query(Boolean.class).single();
    }

    private long activeTokens(TestUser user) {
        return jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE user_id = :id AND revoked_at IS NULL")
                .param("id", user.id()).query(Long.class).single();
    }

    private void expire(String refreshToken) {
        jdbc.sql("UPDATE refresh_tokens SET expires_at = now() - interval '1 second' WHERE token_hash = :hash")
                .param("hash", RefreshTokenHash.of(refreshToken)).update();
    }

    private static String loginBody(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }

    private static String refreshTokenOf(MvcTestResult login) {
        var cookie = login.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(cookie).as("cabeçalho Set-Cookie").isNotNull();
        return cookie.substring((COOKIE_NAME + "=").length(), cookie.indexOf(';'));
    }

    private static String jsonField(MvcTestResult result, String field) throws Exception {
        var matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]+)\"")
                .matcher(result.getResponse().getContentAsString());
        assertThat(matcher.find()).as("campo " + field + " na resposta").isTrue();
        return matcher.group(1);
    }

    private static final class RefreshTokenHash {

        static String of(String token) {
            try {
                return HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
            } catch (java.security.NoSuchAlgorithmException ex) {
                throw new IllegalStateException(ex);
            }
        }
    }
}
