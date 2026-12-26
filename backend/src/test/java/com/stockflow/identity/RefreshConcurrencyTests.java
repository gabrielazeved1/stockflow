package com.stockflow.identity;

import static com.stockflow.support.ConcurrentRequests.countStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.ConcurrentRequests;
import com.stockflow.support.TestUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

// a mesma credencial de renovação apresentada ao mesmo tempo (CT-09)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class RefreshConcurrencyTests {

    private static final int CALLS = 10;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void shouldAcceptExactlyOneRefreshWhenTheSameTokenArrivesAtOnce() throws Exception {
        var client = RestClient.builder().baseUrl("http://localhost:" + port).build();
        var user = new TestUsers(jdbc).operator();
        var token = loginAndGetRefreshToken(client, user.email(), user.password());

        var responses = ConcurrentRequests.fire(CALLS, i -> client.post().uri("/api/v1/auth/refresh")
                .header(HttpHeaders.COOKIE, "refresh_token=" + token));

        assertThat(countStatus(responses, 200)).isEqualTo(1);
        assertThat(countStatus(responses, 401)).isEqualTo(CALLS - 1);
        // as perdedoras tratam o token usado como reuso e revogam a credencial nova da vencedora
        var active = jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE user_id = :id AND revoked_at IS NULL")
                .param("id", user.id()).query(Long.class).single();
        assertThat(active).isZero();
    }

    private static String loginAndGetRefreshToken(RestClient client, String email, String password) {
        var response = client.post().uri("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .body("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password))
                .retrieve().toBodilessEntity();
        var cookie = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(cookie).isNotNull();
        return cookie.substring("refresh_token=".length(), cookie.indexOf(';'));
    }
}
