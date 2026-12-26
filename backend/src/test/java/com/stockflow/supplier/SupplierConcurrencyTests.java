package com.stockflow.supplier;

import static com.stockflow.support.ConcurrentRequests.countStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.ConcurrentRequests;
import com.stockflow.support.TestProducts;
import com.stockflow.support.TestSuppliers;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import java.math.BigDecimal;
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

    private static final int PURCHASES = 6;
    private static final String PURCHASE_QUANTITY = "3";

    private RestClient manager;
    private TestSuppliers suppliers;
    private TestProducts products;

    @BeforeEach
    void setUp() {
        manager = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeaders(headers -> headers.set(HttpHeaders.AUTHORIZATION,
                        tokens.header(new TestUsers(jdbc).manager())))
                .build();
        suppliers = new TestSuppliers(manager, jdbc);
        products = new TestProducts(manager, jdbc);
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

    @RepeatedTest(10)
    void ct12ShouldNeverRecordPurchaseAfterSupplierDeactivationTookEffect() throws Exception {
        var supplierId = suppliers.create();
        var productId = products.create("UN");
        jdbc.sql("UPDATE inventory_balances SET quantity = 10 WHERE product_id = :id").param("id", productId).update();

        var responses = ConcurrentRequests.fire(1 + PURCHASES, i -> i == 0
                ? manager.patch().uri("/api/v1/suppliers/{id}/status", supplierId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"active\": false}")
                : manager.post().uri("/api/v1/stock-movements/inbound")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"productId\": %d, \"quantity\": %s, \"reason\": \"PURCHASE\", \"unitCost\": 5, \"supplierId\": %d}"
                                .formatted(productId, PURCHASE_QUANTITY, supplierId)));

        var deactivation = responses.getFirst();
        var purchases = responses.subList(1, responses.size());
        assertThat(deactivation.status()).as(responses.toString()).isEqualTo(200);
        assertThat(countStatus(purchases, 201) + countStatus(purchases, 422)).as(responses.toString())
                .isEqualTo(PURCHASES);
        var accepted = countStatus(purchases, 201);
        assertThat(jdbc.sql("SELECT quantity FROM inventory_balances WHERE product_id = :id").param("id", productId)
                .query(BigDecimal.class).single()).isEqualByComparingTo(10 + 3 * accepted + "");
        assertThat(jdbc.sql("SELECT count(*) FROM stock_movements WHERE product_id = :id").param("id", productId)
                .query(Long.class).single()).isEqualTo((long) accepted);
        // o registro de auditoria da desativação nasce depois do lock de escrita, então toda compra aceita é anterior a ele
        var latePurchases = jdbc.sql("""
                SELECT count(*) FROM stock_movements m
                WHERE m.supplier_id = :id AND m.occurred_at > (
                    SELECT a.occurred_at FROM audit_logs a
                    WHERE a.entity_type = 'SUPPLIER' AND a.entity_id = :id AND a.action = 'DEACTIVATED')
                """).param("id", supplierId).query(Long.class).single();
        assertThat(latePurchases).as(responses.toString()).isZero();
    }
}
