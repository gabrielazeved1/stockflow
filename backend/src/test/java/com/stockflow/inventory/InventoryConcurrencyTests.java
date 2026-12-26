package com.stockflow.inventory;

import static com.stockflow.support.ConcurrentRequests.countStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.ConcurrentRequests;
import com.stockflow.support.TestProducts;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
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

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class InventoryConcurrencyTests {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private RestClient operator;
    private RestClient manager;
    private TestProducts products;

    @BeforeEach
    void setUp() {
        var users = new TestUsers(jdbc);
        operator = client(users.operator());
        manager = client(users.manager());
        products = new TestProducts(manager, jdbc);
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

    @Test
    void ct01ShouldAcceptTwoSimultaneousOutboundsWhenStockCoversBoth() throws Exception {
        var productId = productWithStock(2);

        var responses = ConcurrentRequests.fire(2, i -> outboundOfOne(productId));

        assertThat(countStatus(responses, 201)).as(responses.toString()).isEqualTo(2);
        assertThat(balance(productId)).isEqualByComparingTo("0");
        assertContinuousChain(productId, BigDecimal.ZERO, BigDecimal.ZERO, 3);
    }

    @Test
    void ct02ShouldAcceptOnlyOneOutboundWhenStockCoversOne() throws Exception {
        var productId = productWithStock(1);

        var responses = ConcurrentRequests.fire(2, i -> outboundOfOne(productId));

        assertThat(countStatus(responses, 201)).as(responses.toString()).isEqualTo(1);
        assertThat(countStatus(responses, 422)).isEqualTo(1);
        assertThat(balance(productId)).isEqualByComparingTo("0");
        assertContinuousChain(productId, BigDecimal.ZERO, BigDecimal.ZERO, 2);
    }

    @Test
    void ct03ShouldNeverSellMoreThanTheStock() throws Exception {
        var productId = productWithStock(10);

        var responses = ConcurrentRequests.fire(50, i -> outboundOfOne(productId));

        assertThat(countStatus(responses, 201)).as(responses.toString()).isEqualTo(10);
        assertThat(countStatus(responses, 422)).isEqualTo(40);
        assertThat(responses).filteredOn(r -> r.status() == 422)
                .allSatisfy(r -> assertThat(r.body()).contains("/problems/insufficient-stock"));
        assertThat(balance(productId)).isEqualByComparingTo("0");
        assertContinuousChain(productId, BigDecimal.ZERO, BigDecimal.ZERO, 11);
    }

    @Test
    void ct04ShouldKeepBalanceConsistentWithMixedMovements() throws Exception {
        var productId = productWithStock(10);

        // índices pares são entradas e ímpares são saídas
        var responses = ConcurrentRequests.fire(40, i -> i % 2 == 0
                ? movement("inbound", "{\"productId\": %d, \"quantity\": 1, \"reason\": \"CUSTOMER_RETURN\"}"
                        .formatted(productId))
                : outboundOfOne(productId));

        var inbound = IntStream.range(0, 40).filter(i -> i % 2 == 0).mapToObj(responses::get).toList();
        var outbound = IntStream.range(0, 40).filter(i -> i % 2 == 1).mapToObj(responses::get).toList();
        assertThat(countStatus(inbound, 201)).as(inbound.toString()).isEqualTo(20);
        assertThat(countStatus(outbound, 201) + countStatus(outbound, 422)).as(outbound.toString()).isEqualTo(20);

        var acceptedOutbound = countStatus(outbound, 201);
        var expected = BigDecimal.valueOf(10 + 20 - acceptedOutbound);
        assertThat(balance(productId)).isEqualByComparingTo(expected);
        assertContinuousChain(productId, BigDecimal.ZERO, expected, 1 + 20 + (int) acceptedOutbound);
    }

    @Test
    void ct05ShouldRegisterSimultaneousRetriesWithSameKeyOnlyOnce() throws Exception {
        var productId = productWithStock(1);
        var key = UUID.randomUUID().toString();
        var body = "{\"productId\": %d, \"quantity\": 1, \"reason\": \"SALE\"}".formatted(productId);

        // sem o lock da chave, a segunda falharia no saldo e receberia 422 em vez do reenvio (research R4)
        var responses = ConcurrentRequests.fire(2, i -> operator.post().uri("/api/v1/stock-movements/outbound")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", key)
                .body(body));

        assertThat(countStatus(responses, 201)).as(responses.toString()).isEqualTo(1);
        assertThat(countStatus(responses, 200)).as(responses.toString()).isEqualTo(1);
        assertThat(responses).extracting(r -> r.body().replaceAll(".*\"id\":(\\d+).*", "$1")).containsOnly(
                responses.getFirst().body().replaceAll(".*\"id\":(\\d+).*", "$1"));
        assertThat(balance(productId)).isEqualByComparingTo("0");
        assertContinuousChain(productId, BigDecimal.ZERO, BigDecimal.ZERO, 2);
    }

    @Test
    void ct06ShouldAdjustOverTheBalanceInForceWhenRacingWithOutbounds() throws Exception {
        var productId = productWithStock(10);

        // contagem 100 nunca coincide com o saldo, então o ajuste é sempre aceito
        var responses = ConcurrentRequests.fire(16, i -> i == 0
                ? manager.post().uri("/api/v1/stock-movements/adjustments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .body("{\"productId\": %d, \"countedQuantity\": 100, \"justification\": \"contagem geral do estoque\"}"
                                .formatted(productId))
                : outboundOfOne(productId));

        assertThat(responses.getFirst().status()).as(responses.getFirst().body()).isEqualTo(201);
        var outbound = responses.subList(1, responses.size());
        assertThat(countStatus(outbound, 201) + countStatus(outbound, 422)).as(outbound.toString()).isEqualTo(15);

        var acceptedOutbound = (int) countStatus(outbound, 201);
        var finalBalance = balance(productId);
        assertThat(finalBalance).isNotNegative();
        assertContinuousChain(productId, BigDecimal.ZERO, finalBalance, 1 + 1 + acceptedOutbound);

        var adjustment = jdbc.sql("""
                SELECT counted_quantity, balance_after FROM stock_movements
                WHERE product_id = :id AND type = 'ADJUSTMENT'
                """)
                .param("id", productId)
                .query((rs, n) -> List.of(rs.getBigDecimal(1), rs.getBigDecimal(2)))
                .single();
        assertThat(adjustment.get(0)).isEqualByComparingTo("100");
        assertThat(adjustment.get(1)).isEqualByComparingTo("100");
    }

    @RepeatedTest(5)
    void ct07ShouldNeverLeaveInactiveProductWithStock() throws Exception {
        var productId = products.create("UN");

        var responses = ConcurrentRequests.fire(11, i -> i == 0
                ? manager.patch().uri("/api/v1/products/{id}/status", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"active\": false}")
                : movement("inbound", "{\"productId\": %d, \"quantity\": 1, \"reason\": \"CUSTOMER_RETURN\"}"
                        .formatted(productId)));

        var deactivation = responses.getFirst();
        var inbound = responses.subList(1, responses.size());
        var acceptedInbound = countStatus(inbound, 201);
        assertThat(acceptedInbound + countStatus(inbound, 422)).as(inbound.toString()).isEqualTo(10);

        var active = jdbc.sql("SELECT active FROM products WHERE id = :id")
                .param("id", productId)
                .query(Boolean.class)
                .single();
        var balance = balance(productId);
        // saldo só cresce aqui, então desativar só é possível antes de qualquer entrada gravar
        if (deactivation.status() == 200) {
            assertThat(active).isFalse();
            assertThat(balance).isEqualByComparingTo("0");
            assertThat(acceptedInbound).isZero();
        } else {
            assertThat(deactivation.status()).as(deactivation.body()).isEqualTo(422);
            assertThat(active).isTrue();
            assertThat(balance).isEqualByComparingTo(BigDecimal.valueOf(acceptedInbound));
        }
    }

    private long productWithStock(int quantity) {
        var productId = products.create("UN");
        movement("inbound", "{\"productId\": %d, \"quantity\": %d, \"reason\": \"CUSTOMER_RETURN\"}"
                .formatted(productId, quantity))
                .retrieve()
                .toBodilessEntity();
        return productId;
    }

    private RestClient.RequestHeadersSpec<?> outboundOfOne(long productId) {
        return movement("outbound", "{\"productId\": %d, \"quantity\": 1, \"reason\": \"SALE\"}".formatted(productId));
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
                .defaultHeaders(headers -> headers.set(HttpHeaders.AUTHORIZATION, tokens.header(user)))
                .build();
    }
}
