package com.stockflow.identity;

import static com.stockflow.support.ConcurrentRequests.countStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.ConcurrentRequests;
import com.stockflow.support.ConcurrentRequests.Response;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
import java.util.List;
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

// dois ADMINs se tirando do ar ao mesmo tempo não podem zerar os ADMINs ativos (CT-08, RN20)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class AdminInvariantConcurrencyTests {

    private static final int ROUNDS = 10;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    @Test
    void shouldKeepExactlyOneActiveAdminWhenTwoAdminsDeactivateEachOther() throws Exception {
        var client = RestClient.builder().baseUrl("http://localhost:" + port).build();
        var users = new TestUsers(jdbc);

        for (int round = 0; round < ROUNDS; round++) {
            var pair = newAdminPair(users);
            var responses = ConcurrentRequests.fire(2, i -> i == 0
                    ? deactivate(client, pair.first(), pair.second())
                    : deactivate(client, pair.second(), pair.first()));

            assertExactlyOneWinner(responses);
        }
    }

    @Test
    void shouldKeepExactlyOneActiveAdminWhenOneDemotesTheOtherWhileBeingDeactivated() throws Exception {
        var client = RestClient.builder().baseUrl("http://localhost:" + port).build();
        var users = new TestUsers(jdbc);

        for (int round = 0; round < ROUNDS; round++) {
            var pair = newAdminPair(users);
            var responses = ConcurrentRequests.fire(2, i -> i == 0
                    ? demote(client, pair.first(), pair.second())
                    : deactivate(client, pair.second(), pair.first()));

            assertExactlyOneWinner(responses);
        }
    }

    private record AdminPair(TestUser first, TestUser second) {
    }

    // cada rodada recomeça sem ADMIN ativo, assim o total do banco pode ser conferido
    private AdminPair newAdminPair(TestUsers users) {
        jdbc.sql("UPDATE users SET active = false WHERE role = 'ADMIN'").update();
        return new AdminPair(users.admin(), users.admin());
    }

    private RestClient.RequestHeadersSpec<?> deactivate(RestClient client, TestUser actor, TestUser target) {
        return client.patch().uri("/api/v1/users/" + target.id() + "/status")
                .header(HttpHeaders.AUTHORIZATION, tokens.header(actor.id()))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"active\":false}");
    }

    // o alvo acabou de ser criado, então a versão atual é sempre zero
    private RestClient.RequestHeadersSpec<?> demote(RestClient client, TestUser actor, TestUser target) {
        return client.put().uri("/api/v1/users/" + target.id())
                .header(HttpHeaders.AUTHORIZATION, tokens.header(actor.id()))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"Rebaixado\",\"email\":\"%s\",\"role\":\"OPERATOR\",\"version\":0}"
                        .formatted(target.email()));
    }

    // o perdedor responde 401 se já tinha sido desativado ao autenticar, ou 422 se perdeu a corrida depois
    private void assertExactlyOneWinner(List<Response> responses) {
        assertThat(countStatus(responses, 200)).as("respostas %s", responses).isEqualTo(1);
        assertThat(countStatus(responses, 401) + countStatus(responses, 422)).as("respostas %s", responses)
                .isEqualTo(1);
        var activeAdmins = jdbc.sql("SELECT count(*) FROM users WHERE role = 'ADMIN' AND active = true")
                .query(Long.class).single();
        assertThat(activeAdmins).isEqualTo(1);
    }
}
