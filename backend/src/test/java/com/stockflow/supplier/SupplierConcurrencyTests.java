package com.stockflow.supplier;

import static com.stockflow.support.ConcurrentRequests.countStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.ConcurrentRequests;
import com.stockflow.support.TestSuppliers;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class SupplierConcurrencyTests {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;


    private RestClient manager;

    @BeforeEach
    void setUp() {
        manager = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeaders(headers -> headers.set(HttpHeaders.AUTHORIZATION,
                        tokens.header(new TestUsers(jdbc).manager())))
                .build();
    }

    @RepeatedTest(10)
    void ct13ShouldAcceptExactlyOneOfTwoSimultaneousSuppliersWithTheSameCnpj() throws Exception {
        var cnpj = TestSuppliers.randomCnpj();

        var responses = ConcurrentRequests.fire(2, i -> manager.post().uri("/api/v1/suppliers")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"legalName\": \"Fornecedor %s\", \"cnpj\": \"%s\"}".formatted(UUID.randomUUID(), cnpj)));

        assertThat(countStatus(responses, 201)).as(responses.toString()).isEqualTo(1);
        assertThat(countStatus(responses, 409)).as(responses.toString()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM suppliers WHERE cnpj = :cnpj").param("cnpj", cnpj)
                .query(Long.class).single()).isEqualTo(1);
    }
}
