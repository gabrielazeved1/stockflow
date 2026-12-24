package com.stockflow.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestUsers;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InventoryInvariantTests {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void shouldKeepBalanceEqualToLedgerAfterMixedSequence() {
        var users = new TestUsers(jdbc);
        var operator = basic(users.operator());
        var productId = createProduct(basic(users.manager()));

        // a saída de 9 é recusada e não pode deixar rastro no livro-razão
        String[][] sequence = {
                {"inbound", "10", "CUSTOMER_RETURN"}, {"outbound", "3", "SALE"}, {"outbound", "9", "SALE"},
                {"inbound", "2.000", "CUSTOMER_RETURN"}, {"outbound", "1", "DAMAGE"}, {"outbound", "8", "LOSS"}};
        for (var step : sequence) {
            mvc.post().uri("/api/v1/stock-movements/" + step[0])
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .content("{\"productId\": %d, \"quantity\": %s, \"reason\": \"%s\"}"
                            .formatted(productId, step[1], step[2]))
                    .with(operator)
                    .exchange();
        }

        var ledgerSum = jdbc.sql("SELECT coalesce(sum(quantity_delta), 0) FROM stock_movements WHERE product_id = :id")
                .param("id", productId)
                .query(BigDecimal.class)
                .single();
        var balance = jdbc.sql("SELECT quantity FROM inventory_balances WHERE product_id = :id")
                .param("id", productId)
                .query(BigDecimal.class)
                .single();
        assertThat(balance).isEqualByComparingTo("0");
        assertThat(balance).isEqualByComparingTo(ledgerSum);

        var chain = jdbc.sql("""
                SELECT balance_before, balance_after FROM stock_movements WHERE product_id = :id ORDER BY id
                """)
                .param("id", productId)
                .query((rs, n) -> List.of(rs.getBigDecimal(1), rs.getBigDecimal(2)))
                .list();
        assertThat(chain).hasSize(5);
        for (int i = 1; i < chain.size(); i++) {
            assertThat(chain.get(i).get(0)).isEqualByComparingTo(chain.get(i - 1).get(1));
        }
    }

    private long createProduct(RequestPostProcessor manager) {
        var sku = "INV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        var result = mvc.post().uri("/api/v1/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\": \"%s\", \"name\": \"Produto invariante\", \"unit\": \"UN\"}".formatted(sku))
                .with(manager)
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return jdbc.sql("SELECT id FROM products WHERE sku = :sku").param("sku", sku).query(Long.class).single();
    }

    private static RequestPostProcessor basic(TestUsers.TestUser user) {
        return httpBasic(user.email(), user.password());
    }
}
