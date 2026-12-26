package com.stockflow.catalog;

import static com.stockflow.support.ConcurrentRequests.countStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.ConcurrentRequests;
import com.stockflow.support.TestCategories;
import com.stockflow.support.TestProducts;
import com.stockflow.support.TestSuppliers;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.util.UUID;
import java.util.function.Function;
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
class OptimisticLockConcurrencyTests {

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
    void ct14ShouldKeepExactlyOneOfTwoSimultaneousCategoryEdits() throws Exception {
        var id = new TestCategories(manager, jdbc).createRoot();

        assertOneWinner("categories", "name", "CATEGORY", "/api/v1/categories/", id,
                name -> "{\"name\": \"%s\", \"version\": 0}".formatted(name));
    }

    @RepeatedTest(10)
    void ct14ShouldKeepExactlyOneOfTwoSimultaneousProductEdits() throws Exception {
        var id = new TestProducts(manager, jdbc).create("UN");

        assertOneWinner("products", "name", "PRODUCT", "/api/v1/products/", id,
                name -> "{\"name\": \"%s\", \"version\": 0}".formatted(name));
    }

    @RepeatedTest(10)
    void ct14ShouldKeepExactlyOneOfTwoSimultaneousSupplierEdits() throws Exception {
        var id = new TestSuppliers(manager, jdbc).create();

        assertOneWinner("suppliers", "legal_name", "SUPPLIER", "/api/v1/suppliers/", id,
                name -> "{\"legalName\": \"%s\", \"version\": 0}".formatted(name));
    }

    private void assertOneWinner(String table, String nameColumn, String auditType, String uri, long id,
            Function<String, String> body) throws Exception {
        var names = new String[] {"Edição A " + UUID.randomUUID(), "Edição B " + UUID.randomUUID()};

        var responses = ConcurrentRequests.fire(2, i -> manager.put().uri(uri + id)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body.apply(names[i])));

        // nenhum 500: o conflito do @Version sai do saveAndFlush e vira 409 no handler (FR-036)
        assertThat(countStatus(responses, 200)).as(responses.toString()).isEqualTo(1);
        assertThat(countStatus(responses, 409)).as(responses.toString()).isEqualTo(1);
        var loser = responses.stream().filter(r -> r.status() == 409).findFirst().orElseThrow();
        assertThat(loser.body()).contains("/problems/concurrent-modification");
        var winnerName = names[responses.get(0).status() == 200 ? 0 : 1];
        assertThat(jdbc.sql("SELECT %s FROM %s WHERE id = :id".formatted(nameColumn, table)).param("id", id)
                .query(String.class).single()).isEqualTo(winnerName);
        assertThat(jdbc.sql("SELECT version FROM %s WHERE id = :id".formatted(table)).param("id", id)
                .query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("""
                SELECT count(*) FROM audit_logs
                WHERE entity_type = :type AND entity_id = :id AND action = 'UPDATED'
                """).param("type", auditType).param("id", id).query(Long.class).single()).isEqualTo(1L);
    }
}
