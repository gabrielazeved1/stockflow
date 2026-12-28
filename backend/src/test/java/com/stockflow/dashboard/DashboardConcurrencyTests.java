package com.stockflow.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class DashboardConcurrencyTests {

    private static final int CYCLES = 300;
    private static final int READERS = 3;
    private static final int MINIMUM_READS = 500;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private final JsonMapper json = JsonMapper.builder().build();
    private RestClient manager;

    @BeforeEach
    void setUp() {
        manager = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeaders(headers -> headers.set(HttpHeaders.AUTHORIZATION,
                        tokens.header(new TestUsers(jdbc).manager())))
                .build();
    }

    // o saldo posterior da última movimentação e a presença do produto no estoque baixo vêm de tabelas diferentes
    // e só concordam se o painel ler tudo do mesmo instante
    @Test
    void ct15ShouldNeverShowBalanceAndLowStockFromDifferentMoments() throws Exception {
        var productId = createProductWithMinimumOne();
        var baseline = lowStockTotal(readDashboard());
        var writerDone = new AtomicBoolean();
        var reads = new AtomicInteger();
        var problems = new ConcurrentLinkedQueue<String>();
        var start = new CountDownLatch(1);

        try (var pool = Executors.newFixedThreadPool(1 + READERS)) {
            var writer = pool.submit(() -> {
                start.await();
                try {
                    for (var cycle = 0; cycle < CYCLES; cycle++) {
                        move(productId, "inbound", "CUSTOMER_RETURN");
                        move(productId, "outbound", "SALE");
                    }
                } catch (Exception e) {
                    problems.add("escritor falhou: " + e);
                } finally {
                    writerDone.set(true);
                }
                return null;
            });
            var readers = new ArrayList<Future<?>>();
            for (var reader = 0; reader < READERS; reader++) {
                readers.add(pool.submit(() -> {
                    start.await();
                    while (!writerDone.get()) {
                        try {
                            var violation = violation(readDashboard(), productId, baseline);
                            reads.incrementAndGet();
                            if (violation != null) {
                                problems.add(violation);
                            }
                        } catch (Exception e) {
                            problems.add("leitura falhou: " + e);
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            writer.get();
            for (var reader : readers) {
                reader.get();
            }
        }

        assertThat(problems).as("violações e erros em %d leituras", reads.get()).isEmpty();
        assertThat(reads.get()).as("leituras feitas durante a escrita").isGreaterThan(MINIMUM_READS);
        assertThat(balanceOf(productId)).isEqualByComparingTo("0");
    }

    private long createProductWithMinimumOne() {
        var sku = "CT15-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        manager.post().uri("/api/v1/products")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"sku\": \"%s\", \"name\": \"Produto CT-15\", \"unit\": \"UN\", \"minQuantity\": 1}"
                        .formatted(sku))
                .retrieve()
                .toBodilessEntity();
        return jdbc.sql("SELECT id FROM products WHERE sku = :sku").param("sku", sku).query(Long.class).single();
    }

    private void move(long productId, String direction, String reason) {
        manager.post().uri("/api/v1/stock-movements/" + direction)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body("{\"productId\": %d, \"quantity\": 1, \"reason\": \"%s\"}".formatted(productId, reason))
                .retrieve()
                .toBodilessEntity();
    }

    private JsonNode readDashboard() {
        return json.readTree(manager.get().uri("/api/v1/dashboard").retrieve().body(String.class));
    }

    private static long lowStockTotal(JsonNode dashboard) {
        return dashboard.get("lowStock").get("total").longValue();
    }

    // com saldo 1 o produto sai do estoque baixo (total cai um), com saldo 0 ele está nele (total igual ao inicial)
    private static String violation(JsonNode dashboard, long productId, long baseline) {
        var latestMovements = dashboard.get("latestMovements");
        if (latestMovements.isEmpty() || latestMovements.get(0).get("productId").longValue() != productId) {
            return null;
        }
        var latest = latestMovements.get(0);
        var balanceAfter = latest.get("balanceAfter").decimalValue();
        var expectedTotal = balanceAfter.signum() == 0 ? baseline : baseline - 1;
        var total = lowStockTotal(dashboard);
        if (total == expectedTotal) {
            return null;
        }
        return "saldo posterior %s com estoque baixo %d, esperado %d".formatted(balanceAfter, total, expectedTotal);
    }

    private BigDecimal balanceOf(long productId) {
        return jdbc.sql("SELECT quantity FROM inventory_balances WHERE product_id = :id")
                .param("id", productId).query(BigDecimal.class).single();
    }
}
