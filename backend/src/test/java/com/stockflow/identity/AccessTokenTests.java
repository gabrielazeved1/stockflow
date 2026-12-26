package com.stockflow.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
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
class AccessTokenTests {

    private static final String PROTECTED_URI = "/api/v1/inventory";
    private static final String ADJUSTMENTS_URI = "/api/v1/stock-movements/adjustments";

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
    void shouldAuthenticateWithValidAccessToken() {
        var user = users.operator();

        var status = get(tokens.header(user)).getResponse().getStatus();

        assertThat(status).isNotIn(401, 403);
    }

    @Test
    void shouldRejectRequestWithoutAuthorizationHeader() {
        var result = mvc.get().uri(PROTECTED_URI).exchange();

        assertUnauthorized(result);
    }

    @Test
    void shouldRejectGarbageBearerToken() {
        assertUnauthorized(get("Bearer lixo"));
    }

    @Test
    void shouldRejectTamperedAccessToken() {
        var user = users.operator();
        var foreignKey = new TestTokens("outro-segredo-" + UUID.randomUUID() + UUID.randomUUID());

        assertUnauthorized(get(foreignKey.header(user)));
        assertUnauthorized(get(withAlteredPayload(tokens.header(user))));
    }

    @Test
    void shouldRejectUnsignedToken() {
        var user = users.operator();
        var header = base64Url("{\"alg\":\"none\",\"typ\":\"JWT\"}");
        var payload = base64Url("{\"sub\":\"" + user.id() + "\",\"exp\":" + Instant.now().plusSeconds(600).getEpochSecond() + "}");

        assertUnauthorized(get("Bearer " + header + "." + payload + "."));
    }

    // o decoder padrão do spring aceitaria o token por mais 60 segundos, a tolerância precisa ser zero
    @Test
    void shouldRejectExpiredAccessToken() {
        var user = users.operator();

        assertUnauthorized(get(tokens.expiredHeader(user)));
    }

    @Test
    void shouldRejectTokenOfUnknownUser() {
        assertUnauthorized(get(tokens.header(Long.MAX_VALUE)));
    }

    @Test
    void shouldRejectTokenWithNonNumericSubject() {
        assertUnauthorized(get(tokens.headerForSubject("abc")));
    }

    @Test
    void shouldRejectInactiveUserWithStillValidToken() {
        var user = users.inactive();

        assertUnauthorized(get(tokens.header(user)));
    }

    @Test
    void shouldRejectHttpBasicEvenWithCorrectCredentials() {
        var user = users.operator();

        var result = mvc.get().uri(PROTECTED_URI).with(httpBasic(user.email(), user.password())).exchange();

        assertUnauthorized(result);
    }

    @Test
    void shouldRequireAuthenticationOnActuatorInfo() {
        assertUnauthorized(mvc.get().uri("/actuator/info").exchange());
        assertThat(mvc.get().uri("/actuator/health")).hasStatusOk();
    }

    @Test
    void shouldApplyPromotionOnTheNextRequest() {
        var user = users.operator();
        var token = tokens.header(user);
        assertThat(adjust(token)).isEqualTo(403);

        setRole(user, "MANAGER");

        assertThat(adjust(token)).isNotIn(401, 403);
    }

    @Test
    void shouldApplyDemotionOnTheNextRequest() {
        var user = users.manager();
        var token = tokens.header(user);
        assertThat(adjust(token)).isNotIn(401, 403);

        setRole(user, "OPERATOR");

        assertThat(adjust(token)).isEqualTo(403);
    }

    @Test
    void shouldRejectTheSameTokenAfterDeactivation() {
        var user = users.operator();
        var token = tokens.header(user);
        assertThat(get(token)).hasStatusOk();

        setActive(user, false);

        assertUnauthorized(get(token));
    }

    @Test
    void shouldAcceptTheSameTokenAgainAfterReactivation() {
        var user = users.operator();
        var token = tokens.header(user);
        setActive(user, false);
        assertUnauthorized(get(token));

        setActive(user, true);

        assertThat(get(token)).hasStatusOk();
    }

    private MvcTestResult get(String authorization) {
        return mvc.get().uri(PROTECTED_URI).header(HttpHeaders.AUTHORIZATION, authorization).exchange();
    }

    private void setActive(TestUser user, boolean active) {
        jdbc.sql("UPDATE users SET active = :active WHERE id = :id")
                .param("active", active).param("id", user.id()).update();
    }

    private int adjust(String authorization) {
        return mvc.post().uri(ADJUSTMENTS_URI).contentType(MediaType.APPLICATION_JSON).content("{}")
                .header(HttpHeaders.AUTHORIZATION, authorization).exchange().getResponse().getStatus();
    }

    private void setRole(TestUser user, String role) {
        jdbc.sql("UPDATE users SET role = :role WHERE id = :id").param("role", role).param("id", user.id()).update();
    }

    private static void assertUnauthorized(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/unauthorized");
    }

    private static String withAlteredPayload(String bearer) {
        var parts = bearer.substring("Bearer ".length()).split("\\.");
        var payload = parts[1].toCharArray();
        var index = payload.length / 2;
        payload[index] = payload[index] == 'A' ? 'B' : 'A';
        return "Bearer " + parts[0] + "." + new String(payload) + "." + parts[2];
    }

    private static String base64Url(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
