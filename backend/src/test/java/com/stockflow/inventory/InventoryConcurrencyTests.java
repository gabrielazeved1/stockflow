package com.stockflow.inventory;

import static com.stockflow.support.ConcurrentRequests.countStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.ConcurrentRequests;
import com.stockflow.support.TestProducts;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class InventoryConcurrencyTests {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    private RestClient operator;
    private TestProducts products;

    @BeforeEach
    void setUp() {
        var users = new TestUsers(jdbc);
        operator = client(users.operator());
        products = new TestProducts(client(users.manager()), jdbc);
    }

    @Test
    void shouldAcceptAllSimultaneousInbounds() throws Exception {
        var productId = products.create("UN");

        var responses = ConcurrentRequests.fire(20, i -> movement("inbound", """
                {"productId": %d, "quantity": 1, "reason": "CUSTOMER_RETURN"}
                """.formatted(productId)));

        assertThat(countStatus(responses, 201)).as(responses.toString()).isEqualTo(20);
        assertThat(balance(productId)).isEqualByComparingTo("20");
        assertContinuousChain(productId, BigDecimal.ZERO, new BigDecimal("20"), 20);
    }

    private RestClient.RequestHeadersSpec<?> movement(String kind, String json) {
        return operator.post().uri("/api/v1/stock-movements/" + kind)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(json);
    }

    private void assertContinuousChain(long productId, BigDecimal start, BigDecimal end, int expectedMovements) {
        var chain = jdbc.sql("""
                SELECT balance_before, balance_after FROM stock_movements
                WHERE product_id = :id ORDER BY id
                """)
                .param("id", productId)
                .query((rs, n) -> List.of(rs.getBigDecimal(1), rs.getBigDecimal(2)))
                .list();

        assertThat(chain).hasSize(expectedMovements);
        var expectedBefore = start;
        for (var link : chain) {
            assertThat(link.get(0)).isEqualByComparingTo(expectedBefore);
            expectedBefore = link.get(1);
        }
        assertThat(expectedBefore).isEqualByComparingTo(end);
    }

    private BigDecimal balance(long productId) {
        return jdbc.sql("SELECT quantity FROM inventory_balances WHERE product_id = :id")
                .param("id", productId)
                .query(BigDecimal.class)
                .single();
    }

    private RestClient client(TestUser user) {
        return RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeaders(headers -> headers.setBasicAuth(user.email(), user.password()))
                .build();
    }
}
