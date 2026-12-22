package com.stockflow.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestUsers;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BalanceInitializerTests {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    private RequestPostProcessor manager;

    @BeforeEach
    void setUp() {
        var user = new TestUsers(jdbc).manager();
        manager = httpBasic(user.email(), user.password());
    }

    @AfterEach
    void dropFailingTrigger() {
        jdbc.sql("DROP TRIGGER IF EXISTS fail_balance_insert ON inventory_balances").update();
        jdbc.sql("DROP FUNCTION IF EXISTS fail_balance_insert()").update();
    }

    @Test
    void shouldCreateZeroBalanceWhenProductIsCreated() {
        var sku = uniqueSku();

        assertThat(createProduct(sku)).hasStatus(HttpStatus.CREATED);

        var quantity = jdbc.sql("""
                SELECT b.quantity FROM inventory_balances b JOIN products p ON p.id = b.product_id
                WHERE p.sku = :sku
                """)
                .param("sku", sku)
                .query(BigDecimal.class)
                .single();
        assertThat(quantity).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void shouldNotKeepProductWhenBalanceCreationFails() {
        jdbc.sql("""
                CREATE FUNCTION fail_balance_insert() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    RAISE EXCEPTION 'falha simulada ao criar saldo';
                END $$
                """).update();
        jdbc.sql("""
                CREATE TRIGGER fail_balance_insert BEFORE INSERT ON inventory_balances
                FOR EACH ROW EXECUTE FUNCTION fail_balance_insert()
                """).update();
        var sku = uniqueSku();

        assertThat(createProduct(sku)).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR);

        var products = jdbc.sql("SELECT count(*) FROM products WHERE sku = :sku")
                .param("sku", sku)
                .query(Long.class)
                .single();
        assertThat(products).isZero();
    }

    private MvcTestResult createProduct(String sku) {
        return mvc.post().uri("/api/v1/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"sku": "%s", "name": "Produto com saldo", "unit": "UN"}
                        """.formatted(sku))
                .with(manager)
                .exchange();
    }

    private static String uniqueSku() {
        return "BAL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
