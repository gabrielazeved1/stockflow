package com.stockflow.perf;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TemporaryDatabase;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

// roda num banco descartável porque a verificação lê o banco inteiro e o compartilhado guarda dados de outros testes
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class VerifyInvariantsTests {

    private static final Path SCRIPT = Path.of("perf/verify-invariants.sql");
    private static final List<String> CHECKS = List.of("saldo_negativo", "saldo_diferente_do_ultimo_movimento",
            "cadeia_quebrada", "rn18_fornecedor", "rn19_hierarquia", "rn17_inativo_com_saldo", "rn22_cnpj",
            "unicidade");

    @Autowired
    private JdbcClient admin;

    @Autowired
    private PostgreSQLContainer postgres;

    private TemporaryDatabase database;
    private JdbcClient jdbc;
    private TransactionTemplate transaction;
    private long productId;
    private long categoryId;
    private long userId;

    @BeforeAll
    void createDatabaseWithAValidDataSet() {
        database = TemporaryDatabase.migrated(admin, postgres);
        jdbc = database.jdbc();
        transaction = new TransactionTemplate(new DataSourceTransactionManager(database.dataSource()));
        userId = jdbc.sql("""
                INSERT INTO users (name, email, password_hash, role)
                VALUES ('Gerente', 'gerente@stockflow.test', 'hash', 'MANAGER') RETURNING id
                """).query(Long.class).single();
        var supplierId = jdbc.sql("""
                INSERT INTO suppliers (legal_name, cnpj) VALUES ('Fornecedor', '11222333000181') RETURNING id
                """).query(Long.class).single();
        var rootId = jdbc.sql("INSERT INTO categories (name) VALUES ('Raiz') RETURNING id")
                .query(Long.class).single();
        categoryId = jdbc.sql("INSERT INTO categories (name, parent_id) VALUES ('Filha', :root) RETURNING id")
                .param("root", rootId).query(Long.class).single();
        productId = jdbc.sql("""
                INSERT INTO products (sku, name, unit, category_id) VALUES ('REF-1', 'Produto', 'UN', :category)
                RETURNING id
                """).param("category", categoryId).query(Long.class).single();
        jdbc.sql("INSERT INTO inventory_balances (product_id, quantity) VALUES (:product, 5)")
                .param("product", productId).update();
        jdbc.sql("""
                INSERT INTO stock_movements (product_id, type, reason, quantity_delta, balance_before, balance_after,
                    unit_cost, idempotency_key, request_hash, created_by, supplier_id, occurred_at)
                VALUES (:product, 'INBOUND', 'PURCHASE', 5, 0, 5, 1, 'k-1', :hash, :user, :supplier,
                    now() - interval '2 days')
                """).param("product", productId).param("hash", "a".repeat(64)).param("user", userId)
                .param("supplier", supplierId).update();
    }

    @AfterAll
    void dropDatabase() {
        database.close();
    }

    @Test
    void shouldReportEveryCheckWithZeroViolationsOnAValidDataSet() {
        assertThat(violations()).containsOnlyKeys(CHECKS).allSatisfy((name, count) -> assertThat(count).isZero());
    }

    @Test
    void shouldDetectBalanceDifferentFromTheLastMovement() {
        assertOnlyViolates("saldo_diferente_do_ultimo_movimento",
                () -> jdbc.sql("UPDATE inventory_balances SET quantity = 7").update());
    }

    @Test
    void shouldDetectBrokenChain() {
        assertOnlyViolates("cadeia_quebrada", () -> {
            jdbc.sql("""
                    INSERT INTO stock_movements (product_id, type, reason, quantity_delta, balance_before,
                        balance_after, idempotency_key, request_hash, created_by, occurred_at)
                    VALUES (:product, 'INBOUND', 'CUSTOMER_RETURN', 1, 9, 10, 'k-2', :hash, :user, now() - interval '1 day')
                    """).param("product", productId).param("hash", "b".repeat(64)).param("user", userId).update();
            jdbc.sql("UPDATE inventory_balances SET quantity = 10").update();
        });
    }

    @Test
    void shouldDetectActiveProductInInactiveCategory() {
        assertOnlyViolates("rn19_hierarquia", () ->
                jdbc.sql("UPDATE categories SET active = false WHERE id = :id").param("id", categoryId).update());
    }

    @Test
    void shouldDetectGrandchildCategory() {
        assertOnlyViolates("rn19_hierarquia", () -> jdbc.sql("INSERT INTO categories (name, parent_id) VALUES ('Neta', :parent)")
                .param("parent", categoryId).update());
    }

    @Test
    void shouldDetectInactiveProductWithBalance() {
        assertOnlyViolates("rn17_inativo_com_saldo", () -> jdbc.sql("UPDATE products SET active = false").update());
    }

    @Test
    void shouldDetectInvalidCnpj() {
        assertOnlyViolates("rn22_cnpj", () ->
                jdbc.sql("INSERT INTO suppliers (legal_name, cnpj) VALUES ('Ruim', '11222333000182')").update());
    }

    @Test
    void shouldDetectCnpjWithRepeatedDigits() {
        assertOnlyViolates("rn22_cnpj", () ->
                jdbc.sql("INSERT INTO suppliers (legal_name, cnpj) VALUES ('Repetido', '11111111111111')").update());
    }

    // a mudança é feita e medida dentro de uma transação que sempre volta atrás, para o conjunto válido não se perder
    private void assertOnlyViolates(String check, Runnable change) {
        transaction.executeWithoutResult(status -> {
            change.run();
            var found = violations();
            assertThat(found.get(check)).as(check).isGreaterThanOrEqualTo(1);
            found.remove(check);
            assertThat(found).as("demais verificações").allSatisfy((name, count) -> assertThat(count).as(name).isZero());
            status.setRollbackOnly();
        });
    }

    private Map<String, Long> violations() {
        String sql;
        try {
            sql = Files.readString(SCRIPT);
        } catch (IOException e) {
            throw new IllegalStateException("não foi possível ler " + SCRIPT, e);
        }
        var result = new LinkedHashMap<String, Long>();
        jdbc.sql(sql).query((rs, row) -> result.put(rs.getString("nome"), rs.getLong("violacoes"))).list();
        return result;
    }
}
