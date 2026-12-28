package com.stockflow.perf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TemporaryDatabase;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.postgresql.PostgreSQLContainer;

// grava e comenta tabela, então não usa @Transactional: cada banco é descartável e some ao fim
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReferenceDataTests {

    private static final Path REFERENCE_DATA = Path.of("perf/reference-data.sql");
    private static final Path VERIFY_INVARIANTS = Path.of("perf/verify-invariants.sql");
    private static final String PASSWORD = "senha-so-de-teste";
    private static final String GENERATE = """
            SELECT reference_data.generate(p_products => 200, p_categories => 20, p_suppliers => 10, p_users => 8,
                p_movements => 4000, p_seed => 0.42, p_password => '%s', p_bcrypt_cost => 4)
            """.formatted(PASSWORD);
    private static final String BUSINESS_CHECKSUM = """
            SELECT md5(
                (SELECT string_agg(concat_ws('|', sku, name, unit, cost_price, sale_price, min_quantity, active), ';'
                        ORDER BY sku) FROM products)
                || (SELECT string_agg(concat_ws('|', p.sku, m.type, m.reason, m.quantity_delta, m.balance_after,
                        m.unit_cost, s.cnpj), ';' ORDER BY p.sku, m.id)
                    FROM stock_movements m JOIN products p ON p.id = m.product_id
                    LEFT JOIN suppliers s ON s.id = m.supplier_id))
            """;

    @Autowired
    private JdbcClient admin;

    @Autowired
    private PostgreSQLContainer postgres;

    private TemporaryDatabase generated;
    private JdbcClient jdbc;

    @BeforeAll
    void generateOnce() {
        generated = prepared();
        jdbc = generated.jdbc();
        jdbc.sql(GENERATE).query(String.class).single();
    }

    @AfterAll
    void dropDatabase() {
        generated.close();
    }

    @Test
    void shouldGenerateTheExactCountsOfEachTable() {
        assertThat(count("products")).isEqualTo(200);
        assertThat(count("inventory_balances")).isEqualTo(200);
        assertThat(count("categories")).isEqualTo(20);
        assertThat(count("suppliers")).isEqualTo(10);
        assertThat(count("users")).isEqualTo(8);
        assertThat(count("stock_movements")).isEqualTo(4000);
        assertThat(count("audit_logs")).isZero();
    }

    @Test
    void shouldPassEveryInvariantCheck() throws IOException {
        var results = new LinkedHashMap<String, Long>();
        jdbc.sql(Files.readString(VERIFY_INVARIANTS))
                .query((rs, row) -> results.put(rs.getString("nome"), rs.getLong("violacoes"))).list();

        assertThat(results).hasSize(8).allSatisfy((name, violations) -> assertThat(violations).as(name).isZero());
    }

    @Test
    void shouldBuildTwoLevelActiveCategories() {
        assertThat(count("categories WHERE parent_id IS NULL")).isEqualTo(2);
        assertThat(count("categories WHERE parent_id IS NOT NULL")).isEqualTo(18);
        assertThat(count("categories WHERE NOT active")).isZero();
        assertThat(count("categories c JOIN categories parent ON parent.id = c.parent_id "
                + "WHERE parent.parent_id IS NOT NULL")).isZero();
        assertThat(count("products p JOIN categories c ON c.id = p.category_id WHERE c.parent_id IS NULL")).isZero();
    }

    @Test
    void shouldLeaveInactiveProductsWithZeroBalance() {
        assertThat(count("products WHERE NOT active")).isEqualTo(4);
        assertThat(count("products p JOIN inventory_balances b ON b.product_id = p.id "
                + "WHERE NOT p.active AND b.quantity <> 0")).isZero();
    }

    @Test
    void shouldTieSuppliersAndCostsToTheRightReasons() {
        assertThat(count("stock_movements m JOIN suppliers s ON s.id = m.supplier_id WHERE NOT s.active")).isZero();
        assertThat(count("stock_movements WHERE reason IN ('PURCHASE', 'RETURN_TO_SUPPLIER') "
                + "AND supplier_id IS NULL")).isZero();
        assertThat(count("stock_movements WHERE reason NOT IN ('PURCHASE', 'RETURN_TO_SUPPLIER') "
                + "AND supplier_id IS NOT NULL")).isZero();
        assertThat(count("stock_movements WHERE (reason = 'PURCHASE') <> (unit_cost IS NOT NULL)")).isZero();
    }

    @Test
    void shouldRecordAdjustmentsOnlyByManagersAndAdminsWithNotes() {
        assertThat(count("stock_movements WHERE type = 'ADJUSTMENT'")).isPositive();
        assertThat(count("stock_movements m JOIN users u ON u.id = m.created_by "
                + "WHERE m.type = 'ADJUSTMENT' AND u.role = 'OPERATOR'")).isZero();
        assertThat(count("stock_movements WHERE type = 'ADJUSTMENT' AND length(trim(notes)) < 10")).isZero();
    }

    @Test
    void shouldKeepWholeUnitsIntegerAndTheOthersWithinThreeDecimals() {
        assertThat(count("stock_movements m JOIN products p ON p.id = m.product_id WHERE p.unit IN ('UN', 'CX', 'PCT') "
                + "AND (m.quantity_delta <> trunc(m.quantity_delta) OR m.balance_after <> trunc(m.balance_after))"))
                .isZero();
        assertThat(count("products WHERE unit IN ('UN', 'CX', 'PCT') AND min_quantity <> trunc(min_quantity)")).isZero();
        assertThat(count("products WHERE unit IN ('KG', 'L', 'M')")).isPositive();
    }

    @Test
    void shouldSpreadMovementsOverMonthsEndingInThePastWithEveryReason() {
        assertThat(jdbc.sql("SELECT min(occurred_at) < now() - interval '10 months' FROM stock_movements")
                .query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("SELECT max(occurred_at) < now() FROM stock_movements").query(Boolean.class).single())
                .isTrue();
        assertThat(jdbc.sql("SELECT count(DISTINCT reason) FROM stock_movements").query(Long.class).single())
                .isEqualTo(8);
    }

    @Test
    void shouldCreateUsersWithBcryptHashesAndEveryRole() {
        var hashes = jdbc.sql("SELECT password_hash FROM users").query(String.class).list();
        var encoder = new BCryptPasswordEncoder();

        assertThat(hashes).hasSize(8).allSatisfy(hash -> {
            assertThat(hash).startsWith("{bcrypt}$2a$");
            assertThat(encoder.matches(PASSWORD, hash.substring("{bcrypt}".length()))).isTrue();
        });
        assertThat(jdbc.sql("SELECT DISTINCT role FROM users").query(String.class).set())
                .containsExactlyInAnyOrder("ADMIN", "MANAGER", "OPERATOR");
        assertThat(count("users WHERE email !~ '^ref-(admin|manager|operator)-[0-9]{2}@stockflow\\.test$'")).isZero();
        assertThat(count("users WHERE NOT active")).isZero();
    }

    @Test
    void shouldLeaveAboutFivePercentOfProductsWithoutMovements() {
        assertThat(count("products p WHERE NOT EXISTS (SELECT 1 FROM stock_movements m WHERE m.product_id = p.id)"))
                .isEqualTo(10);
    }

    @Test
    void shouldGiveEveryReferenceUserAtLeastOneMovement() {
        assertThat(count("users u WHERE NOT EXISTS (SELECT 1 FROM stock_movements m WHERE m.created_by = u.id)"))
                .isZero();
    }

    @Test
    void shouldLeaveSomeActiveProductBelowItsMinimum() {
        assertThat(count("inventory_balances b JOIN products p ON p.id = b.product_id "
                + "WHERE p.active AND b.quantity < p.min_quantity")).isPositive();
    }

    @Test
    void shouldKeepImmutabilityTriggersEnabledAndConstraintsValidated() {
        assertThat(count("pg_trigger WHERE tgrelid IN ('stock_movements'::regclass, 'audit_logs'::regclass) "
                + "AND NOT tgisinternal")).isPositive();
        assertThat(count("pg_trigger WHERE tgrelid IN ('stock_movements'::regclass, 'audit_logs'::regclass) "
                + "AND NOT tgisinternal AND tgenabled <> 'O'")).isZero();
        // a V10 criou esta como not valid de propósito, por causa das compras antigas imutáveis
        assertThat(jdbc.sql("SELECT conname FROM pg_constraint WHERE NOT convalidated").query(String.class).set())
                .isEqualTo(Set.of("ck_movements_supplier_required"));
    }

    @Test
    void shouldProduceTheSameBusinessDataInTwoFreshDatabases() {
        try (var other = prepared()) {
            other.jdbc().sql(GENERATE).query(String.class).single();

            assertThat(other.jdbc().sql(BUSINESS_CHECKSUM).query(String.class).single())
                    .isEqualTo(jdbc.sql(BUSINESS_CHECKSUM).query(String.class).single());
        }
    }

    @Test
    void shouldChangeNothingWhenTheDataIsAlreadyThere() {
        var checksum = jdbc.sql(BUSINESS_CHECKSUM).query(String.class).single();

        var message = jdbc.sql(GENERATE).query(String.class).single();

        assertThat(message).contains("já está presente");
        assertThat(count("products")).isEqualTo(200);
        assertThat(count("stock_movements")).isEqualTo(4000);
        assertThat(jdbc.sql(BUSINESS_CHECKSUM).query(String.class).single()).isEqualTo(checksum);
    }

    @Test
    void shouldRefuseWhenAProductWasAddedAfterGenerating() {
        try (var database = prepared()) {
            var other = database.jdbc();
            other.sql(GENERATE).query(String.class).single();
            other.sql("INSERT INTO products (sku, name, unit) VALUES ('EXTRA-1', 'Produto extra', 'UN')").update();

            assertThatThrownBy(() -> other.sql(GENERATE).query(String.class).single())
                    .isInstanceOf(DataAccessException.class)
                    .hasMessageContaining("difere")
                    .hasMessageContaining("Recrie o banco");
            assertThat(other.sql("SELECT count(*) FROM products").query(Long.class).single()).isEqualTo(201);
            assertThat(other.sql("SELECT count(*) FROM stock_movements").query(Long.class).single()).isEqualTo(4000);
        }
    }

    @Test
    void shouldRefuseANonEmptyDatabaseWithoutMarkerAndInsertNothing() {
        try (var database = prepared()) {
            var other = database.jdbc();
            other.sql("INSERT INTO products (sku, name, unit) VALUES ('ANTIGO-1', 'Produto antigo', 'UN')").update();

            assertThatThrownBy(() -> other.sql(GENERATE).query(String.class).single())
                    .isInstanceOf(DataAccessException.class)
                    .hasMessageContaining("Recrie o banco");
            assertThat(counts(other)).isEqualTo(Map.of("products", 1L));
        }
    }

    private TemporaryDatabase prepared() {
        var database = TemporaryDatabase.migrated(admin, postgres);
        try {
            database.jdbc().sql("CREATE EXTENSION IF NOT EXISTS pgcrypto").update();
            database.jdbc().sql(Files.readString(REFERENCE_DATA)).update();
        } catch (IOException e) {
            database.close();
            throw new IllegalStateException("não foi possível ler " + REFERENCE_DATA, e);
        }
        return database;
    }

    private long count(String fromClause) {
        return jdbc.sql("SELECT count(*) FROM " + fromClause).query(Long.class).single();
    }

    private static Map<String, Long> counts(JdbcClient database) {
        var result = new LinkedHashMap<String, Long>();
        for (var table : List.of("products", "categories", "suppliers", "stock_movements")) {
            var total = database.sql("SELECT count(*) FROM " + table).query(Long.class).single();
            if (total > 0) {
                result.put(table, total);
            }
        }
        return result;
    }
}
