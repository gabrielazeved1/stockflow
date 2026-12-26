package com.stockflow.identity;

import static com.stockflow.support.ConcurrentRequests.countStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.ConcurrentRequests;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.util.UUID;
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

// a checagem de existência não basta, o índice único é quem decide a corrida (RN22)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class UserEmailConcurrencyTests {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    @Test
    void shouldCreateExactlyOneUserWhenTwoRequestsUseTheSameEmail() throws Exception {
        var client = RestClient.builder().baseUrl("http://localhost:" + port).build();
        var authorization = tokens.header(new TestUsers(jdbc).admin().id());
        var email = "corrida-" + UUID.randomUUID() + "@stockflow.local";
        var body = "{\"name\":\"Maria\",\"email\":\"%s\",\"role\":\"OPERATOR\",\"password\":\"senha-inicial-123\"}"
                .formatted(email);

        var responses = ConcurrentRequests.fire(2, i -> client.post().uri("/api/v1/users")
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body));

        assertThat(countStatus(responses, 201)).isEqualTo(1);
        assertThat(countStatus(responses, 409)).isEqualTo(1);
        var stored = jdbc.sql("SELECT count(*) FROM users WHERE lower(email) = :email")
                .param("email", email).query(Long.class).single();
        assertThat(stored).isEqualTo(1);
    }
}
