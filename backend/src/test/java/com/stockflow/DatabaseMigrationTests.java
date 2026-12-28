package com.stockflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DatabaseMigrationTests {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PostgreSQLContainer postgres;

    @Test
    void shouldInstallSearchExtensions() {
        var extensions = jdbc.sql("SELECT extname FROM pg_extension").query(String.class).list();

        assertThat(extensions).contains("unaccent", "pg_trgm");
    }

    @Test
    void shouldRemoveAccentsWithImmutableFunction() {
        var result = jdbc.sql("SELECT immutable_unaccent('Açúcar Orgânico')").query(String.class).single();

        assertThat(result).isEqualTo("Acucar Organico");
    }

    @Test
    @Transactional
    void shouldBlockUpdateAndDeleteOnImmutableTables() {
        jdbc.sql("CREATE TABLE immutability_probe (id int)").update();
        jdbc.sql("""
                CREATE TRIGGER immutability_probe_guard
                BEFORE UPDATE OR DELETE ON immutability_probe
                FOR EACH ROW EXECUTE FUNCTION prevent_modification()
                """).update();
        jdbc.sql("INSERT INTO immutability_probe VALUES (1)").update();

        assertThatThrownBy(() -> jdbc.sql("UPDATE immutability_probe SET id = 2").update())
                .hasMessageContaining("imutável");
    }

    @Test
    void shouldRejectDuplicateEmailIgnoringCase() {
        var email = uniqueEmail();
        insertUser(email, "OPERATOR");

        assertThatThrownBy(() -> insertUser(email.toUpperCase(), "OPERATOR")).isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldRejectUnknownRole() {
        assertThatThrownBy(() -> insertUser(uniqueEmail(), "SUPERVISOR")).isInstanceOf(DataAccessException.class);
    }

    @ParameterizedTest
    @MethodSource("invalidProducts")
    void shouldRejectInvalidProduct(Map<String, Object> overrides) {
        assertThatThrownBy(() -> insertProduct(overrides)).isInstanceOf(DataAccessException.class);
    }

    static Stream<Arguments> invalidProducts() {
        return Stream.of(
                Arguments.of(Named.of("sku minúsculo", Map.of("sku", "tec-" + suffix()))),
                Arguments.of(Named.of("sku fora do padrão", Map.of("sku", "-TEC" + suffix()))),
                Arguments.of(Named.of("nome em branco", Map.of("name", "   "))),
                Arguments.of(Named.of("unidade inválida", Map.of("unit", "XX"))),
                Arguments.of(Named.of("mínimo negativo", Map.of("min_quantity", -1))));
    }

    @Test
    void shouldRejectNegativeBalance() {
        var productId = insertProduct(Map.of());

        assertThatThrownBy(() -> jdbc.sql("INSERT INTO inventory_balances (product_id, quantity) VALUES (:id, -1)")
                .param("id", productId)
                .update())
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldAcceptValidMovements() {
        assertThatCode(() -> insertMovement(Map.of())).doesNotThrowAnyException();
        assertThatCode(() -> insertMovement(validAdjustment())).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @MethodSource("invalidMovements")
    void shouldRejectInvalidMovement(Map<String, Object> overrides) {
        assertThatThrownBy(() -> insertMovement(overrides)).isInstanceOf(DataAccessException.class);
    }

    static Stream<Arguments> invalidMovements() {
        var adjustment = new HashMap<>(validAdjustment());
        adjustment.put("notes", "curta");
        return Stream.of(
                Arguments.of(Named.of("variação zero", Map.of("quantity_delta", 0, "balance_after", 0))),
                Arguments.of(Named.of("entrada negativa",
                        Map.of("quantity_delta", -5, "balance_before", 5, "balance_after", 0))),
                Arguments.of(Named.of("saída positiva", nullCost(Map.of("type", "OUTBOUND", "reason", "SALE")))),
                Arguments.of(Named.of("saldo posterior incoerente", Map.of("balance_after", 6))),
                Arguments.of(Named.of("saldo posterior negativo", nullCost(Map.of("type", "OUTBOUND", "reason", "SALE",
                        "quantity_delta", -1, "balance_before", 0, "balance_after", -1)))),
                Arguments.of(Named.of("motivo incompatível", nullCost(Map.of("reason", "SALE")))),
                Arguments.of(Named.of("contagem fora de ajuste", Map.of("counted_quantity", 5))),
                Arguments.of(Named.of("compra sem custo", nullCost(Map.of()))),
                Arguments.of(Named.of("custo fora de compra", Map.of("reason", "CUSTOMER_RETURN"))),
                Arguments.of(Named.of("custo negativo", Map.of("unit_cost", -1))),
                Arguments.of(Named.of("ajuste com justificativa curta", adjustment)));
    }

    @Test
    void shouldAcceptPurchaseAndReturnToSupplierWithSupplier() {
        assertThatCode(() -> {
            insertMovement(Map.of());
            insertMovement(nullCost(Map.of("type", "OUTBOUND", "reason", "RETURN_TO_SUPPLIER",
                    "quantity_delta", -2, "balance_before", 5, "balance_after", 3)));
        }).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectPurchaseAndReturnToSupplierWithoutSupplier() {
        var purchase = new HashMap<String, Object>();
        purchase.put("supplier_id", null);
        var returned = new HashMap<>(nullCost(Map.of("type", "OUTBOUND", "reason", "RETURN_TO_SUPPLIER",
                "quantity_delta", -2, "balance_before", 5, "balance_after", 3)));
        returned.put("supplier_id", null);

        assertThatThrownBy(() -> insertMovement(purchase)).hasMessageContaining("ck_movements_supplier_required");
        assertThatThrownBy(() -> insertMovement(returned)).hasMessageContaining("ck_movements_supplier_required");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CUSTOMER_RETURN", "SALE"})
    void shouldRejectSupplierOnReasonsThatDoNotAcceptIt(String reason) {
        var inbound = reason.equals("CUSTOMER_RETURN");
        var overrides = new HashMap<String, Object>(nullCost(inbound
                ? Map.of("reason", reason)
                : Map.of("type", "OUTBOUND", "reason", reason, "quantity_delta", -1, "balance_before", 5,
                        "balance_after", 4)));
        overrides.put("supplier_id", insertSupplier(Map.of()));

        assertThatThrownBy(() -> insertMovement(overrides)).hasMessageContaining("ck_movements_supplier_reason");
    }

    @Test
    void shouldRejectUnknownSupplier() {
        assertThatThrownBy(() -> insertMovement(Map.of("supplier_id", 999_999_999L)))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldKeepMovementsImmutableWithSupplier() {
        var id = insertMovement(Map.of());

        assertThatThrownBy(() -> jdbc.sql("UPDATE stock_movements SET supplier_id = NULL WHERE id = :id")
                .param("id", id).update()).hasMessageContaining("imutável");
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM stock_movements WHERE id = :id").param("id", id).update())
                .hasMessageContaining("imutável");
    }

    // uma compra gravada antes da fase não tem fornecedor e não pode ser alterada, então a regra nova só vale daqui em diante
    @Test
    void shouldKeepPurchaseWithoutSupplierRecordedBeforeTheMigration() {
        var database = "legacy_" + suffix().toLowerCase();
        jdbc.sql("CREATE DATABASE " + database).update();
        try {
            var dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + database + "$1"),
                    postgres.getUsername(), postgres.getPassword());
            migrate(dataSource, "9");
            var legacy = JdbcClient.create(dataSource);
            var userId = legacy.sql("""
                    INSERT INTO users (name, email, password_hash, role)
                    VALUES ('Antigo', 'antigo@stockflow.local', 'hash', 'OPERATOR') RETURNING id
                    """).query(Long.class).single();
            var productId = legacy.sql("""
                    INSERT INTO products (sku, name, unit) VALUES ('LEGADO-1', 'Produto antigo', 'UN') RETURNING id
                    """).query(Long.class).single();
            legacy.sql("""
                    INSERT INTO stock_movements (product_id, type, reason, quantity_delta, balance_before,
                        balance_after, unit_cost, idempotency_key, request_hash, created_by)
                    VALUES (:product, 'INBOUND', 'PURCHASE', 5, 0, 5, 10, 'chave-antiga', :hash, :user)
                    """).param("product", productId).param("hash", "a".repeat(64)).param("user", userId).update();

            migrate(dataSource, null);

            assertThat(legacy.sql("SELECT count(*) FROM stock_movements WHERE idempotency_key = 'chave-antiga'")
                    .query(Long.class).single()).isEqualTo(1);
            assertThat(legacy.sql("""
                    SELECT count(*) FROM stock_movements
                    WHERE idempotency_key = 'chave-antiga' AND supplier_id IS NULL
                    """).query(Long.class).single()).isEqualTo(1);
            assertThat(legacy.sql("SELECT convalidated FROM pg_constraint WHERE conname = 'ck_movements_supplier_required'")
                    .query(Boolean.class).single()).isFalse();
            assertThat(legacy.sql("SELECT convalidated FROM pg_constraint WHERE conname = 'ck_movements_supplier_reason'")
                    .query(Boolean.class).single()).isTrue();
        } finally {
            jdbc.sql("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)").update();
        }
    }

    private static void migrate(DataSource dataSource, String target) {
        var configuration = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
        if (target != null) {
            configuration.target(target);
        }
        configuration.load().migrate();
    }

    @Test
    void shouldRejectDuplicateIdempotencyKeyForSameUser() {
        var userId = insertUser(uniqueEmail(), "OPERATOR");
        var key = UUID.randomUUID().toString();
        insertMovement(Map.of("created_by", userId, "idempotency_key", key));

        assertThatThrownBy(() -> insertMovement(Map.of("created_by", userId, "idempotency_key", key)))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldBlockUpdateDeleteAndTruncateOnStockMovements() {
        var id = insertMovement(Map.of());

        assertThatThrownBy(() -> jdbc.sql("UPDATE stock_movements SET notes = 'alterada' WHERE id = :id")
                .param("id", id).update())
                .hasMessageContaining("imutável");
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM stock_movements WHERE id = :id").param("id", id).update())
                .hasMessageContaining("imutável");
        assertThatThrownBy(() -> jdbc.sql("TRUNCATE stock_movements").update())
                .hasMessageContaining("imutável");
    }

    @Test
    void shouldRejectDuplicateRefreshTokenHash() {
        var userId = insertUser(uniqueEmail(), "OPERATOR");
        var hash = tokenHash();
        insertRefreshToken(userId, hash);

        assertThatThrownBy(() -> insertRefreshToken(userId, hash)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldRejectRefreshTokenOfUnknownUser() {
        assertThatThrownBy(() -> insertRefreshToken(Long.MAX_VALUE, tokenHash()))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldAcceptRefreshTokenWithoutRevocationDate() {
        var userId = insertUser(uniqueEmail(), "OPERATOR");

        assertThatCode(() -> insertRefreshToken(userId, tokenHash())).doesNotThrowAnyException();
    }

    @Test
    void shouldIndexActiveRefreshTokensByUser() {
        var definition = jdbc.sql("""
                SELECT indexdef FROM pg_indexes
                WHERE indexname = 'ix_refresh_tokens_active_by_user'
                """)
                .query(String.class)
                .single();

        assertThat(definition).contains("(user_id)").contains("revoked_at IS NULL");
    }

    @Test
    void shouldCoverTheMovementColumnsTheDashboardReadsByPeriod() {
        var definition = jdbc.sql("SELECT indexdef FROM pg_indexes WHERE indexname = 'ix_movements_period_covering'")
                .query(String.class)
                .single();

        assertThat(definition).contains("(occurred_at) INCLUDE (product_id, type, reason, quantity_delta)");
    }

    @Test
    void shouldAcceptValidAuditLog() {
        assertThatCode(() -> insertAuditLog(Map.of())).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @MethodSource("invalidAuditLogs")
    void shouldRejectInvalidAuditLog(Map<String, Object> overrides) {
        assertThatThrownBy(() -> insertAuditLog(overrides)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldBlockUpdateDeleteAndTruncateOnAuditLogs() {
        var id = insertAuditLog(Map.of());

        assertThatThrownBy(() -> jdbc.sql("UPDATE audit_logs SET action = 'UPDATED' WHERE id = :id")
                .param("id", id).update())
                .hasMessageContaining("A tabela audit_logs é imutável");
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM audit_logs WHERE id = :id").param("id", id).update())
                .hasMessageContaining("imutável");
        assertThatThrownBy(() -> jdbc.sql("TRUNCATE audit_logs").update())
                .hasMessageContaining("imutável");
    }

    private long insertAuditLog(Map<String, Object> overrides) {
        var values = new HashMap<String, Object>(Map.of(
                "entity_type", "PRODUCT",
                "entity_id", 1L,
                "action", "CREATED",
                "actor_id", insertUser(uniqueEmail(), "ADMIN"),
                "changes", "{\"name\": {\"from\": null, \"to\": \"Café\"}}"));
        values.putAll(overrides);
        return jdbc.sql("""
                INSERT INTO audit_logs (entity_type, entity_id, action, actor_id, changes)
                VALUES (:entity_type, :entity_id, :action, :actor_id, CAST(:changes AS jsonb))
                RETURNING id
                """)
                .params(values)
                .query(Long.class)
                .single();
    }

    private static Stream<Arguments> invalidAuditLogs() {
        return Stream.of(
                Arguments.of(Named.of("tipo de cadastro desconhecido", Map.of("entity_type", "ORDER"))),
                Arguments.of(Named.of("ação desconhecida", Map.of("action", "DELETED"))),
                Arguments.of(Named.of("changes que não é objeto", Map.of("changes", "[]"))),
                Arguments.of(Named.of("autor inexistente", Map.of("actor_id", 999_999_999L))));
    }

    @Test
    void shouldAcceptSameCategoryNameUnderDifferentParents() {
        var first = insertCategory("Bebidas-" + suffix(), null);
        var second = insertCategory("Frios-" + suffix(), null);
        var name = "Sucos-" + suffix();

        assertThatCode(() -> {
            insertCategory(name, first);
            insertCategory(name, second);
        }).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectSiblingCategoryWithSameNameIgnoringCaseAndAccents() {
        var parent = insertCategory("Raiz-" + suffix(), null);
        var token = suffix();
        insertCategory("Bebidas " + token, parent);

        assertThatThrownBy(() -> insertCategory("BÉBIDAS " + token.toLowerCase(), parent))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldRejectRootCategoriesWithSameName() {
        var name = "Raiz-" + suffix();
        insertCategory(name, null);

        assertThatThrownBy(() -> insertCategory(name.toLowerCase(), null)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldRejectBlankCategoryName() {
        assertThatThrownBy(() -> insertCategory("   ", null)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldRejectCategoryWithUnknownParent() {
        assertThatThrownBy(() -> insertCategory("Órfã-" + suffix(), 999_999_999L))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldRejectCategoryAsItsOwnParent() {
        var id = insertCategory("Raiz-" + suffix(), null);

        assertThatThrownBy(() -> jdbc.sql("UPDATE categories SET parent_id = id WHERE id = :id")
                .param("id", id).update())
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldLeaveNewProductColumnsNullForRowsWithoutThem() {
        var id = insertProduct(Map.of());

        var row = jdbc.sql("SELECT description, category_id, cost_price, sale_price FROM products WHERE id = :id")
                .param("id", id)
                .query((rs, rowNum) -> new Object[] {rs.getString(1), rs.getObject(2), rs.getObject(3), rs.getObject(4)})
                .single();

        assertThat(row).containsOnlyNulls();
    }

    @ParameterizedTest
    @ValueSource(strings = {"cost_price", "sale_price"})
    void shouldRejectNegativeProductPriceAndAcceptZero(String column) {
        var id = insertProduct(Map.of());

        assertThatCode(() -> updateProductColumn(id, column, 0)).doesNotThrowAnyException();
        assertThatThrownBy(() -> updateProductColumn(id, column, -0.01)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldRejectProductWithUnknownCategory() {
        var id = insertProduct(Map.of());

        assertThatThrownBy(() -> updateProductColumn(id, "category_id", 999_999_999L))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldRejectProductDescriptionOverTheLimit() {
        var id = insertProduct(Map.of());

        assertThatCode(() -> updateProductColumn(id, "description", "a".repeat(1000))).doesNotThrowAnyException();
        assertThatThrownBy(() -> updateProductColumn(id, "description", "a".repeat(1001)))
                .isInstanceOf(DataAccessException.class);
    }

    private void updateProductColumn(long id, String column, Object value) {
        jdbc.sql("UPDATE products SET " + column + " = :value WHERE id = :id")
                .param("value", value)
                .param("id", id)
                .update();
    }

    @Test
    void shouldAcceptSupplierWithOnlyLegalName() {
        assertThatCode(() -> insertSupplier(Map.of())).doesNotThrowAnyException();
    }

    @Test
    void shouldAcceptManySuppliersWithoutCnpj() {
        assertThatCode(() -> {
            insertSupplier(Map.of());
            insertSupplier(Map.of());
        }).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectSupplierWithRepeatedCnpj() {
        var cnpj = String.format("%014d", Math.abs(UUID.randomUUID().getMostSignificantBits()) % 100_000_000_000_000L);
        insertSupplier(Map.of("cnpj", cnpj));

        assertThatThrownBy(() -> insertSupplier(Map.of("cnpj", cnpj)))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("uq_suppliers_cnpj");
    }

    @ParameterizedTest
    @MethodSource("invalidSuppliers")
    void shouldRejectInvalidSupplier(Map<String, Object> overrides) {
        assertThatThrownBy(() -> insertSupplier(overrides)).isInstanceOf(DataAccessException.class);
    }

    static Stream<Arguments> invalidSuppliers() {
        return Stream.of(
                Arguments.of(Named.of("razão social em branco", Map.of("legal_name", "   "))),
                Arguments.of(Named.of("cnpj com 13 dígitos", Map.of("cnpj", "1234567890123"))),
                Arguments.of(Named.of("cnpj com pontuação", Map.of("cnpj", "11.222.333/0001-81"))),
                Arguments.of(Named.of("uf inexistente", Map.of("state", "XX"))),
                Arguments.of(Named.of("uf em minúsculas", Map.of("state", "sp"))),
                Arguments.of(Named.of("cep com 7 dígitos", Map.of("zip_code", "1234567"))),
                Arguments.of(Named.of("cep com hífen", Map.of("zip_code", "12345-67"))));
    }

    @Test
    void shouldAcceptEveryBrazilianState() {
        var states = List.of("AC", "AL", "AP", "AM", "BA", "CE", "DF", "ES", "GO", "MA", "MT", "MS", "MG", "PA",
                "PB", "PR", "PE", "PI", "RJ", "RN", "RS", "RO", "RR", "SC", "SP", "SE", "TO");

        assertThatCode(() -> states.forEach(state -> insertSupplier(Map.of("state", state))))
                .doesNotThrowAnyException();
    }

    private long insertSupplier(Map<String, Object> overrides) {
        var values = new HashMap<String, Object>();
        values.put("legal_name", "Fornecedor " + UUID.randomUUID());
        values.put("cnpj", null);
        values.put("state", null);
        values.put("zip_code", null);
        values.putAll(overrides);
        return jdbc.sql("""
                INSERT INTO suppliers (legal_name, cnpj, state, zip_code)
                VALUES (:legal_name, :cnpj, :state, :zip_code)
                RETURNING id
                """)
                .params(values)
                .query(Long.class)
                .single();
    }

    private long insertCategory(String name, Long parentId) {
        return jdbc.sql("INSERT INTO categories (name, parent_id) VALUES (:name, :parentId) RETURNING id")
                .param("name", name)
                .param("parentId", parentId)
                .query(Long.class)
                .single();
    }

    private void insertRefreshToken(long userId, String hash) {
        jdbc.sql("""
                INSERT INTO refresh_tokens (user_id, token_hash, expires_at)
                VALUES (:userId, :hash, now() + interval '7 days')
                """)
                .param("userId", userId)
                .param("hash", hash)
                .update();
    }

    private static String tokenHash() {
        return (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "").substring(0, 64);
    }

    private long insertUser(String email, String role) {
        return jdbc.sql("""
                INSERT INTO users (name, email, password_hash, role)
                VALUES ('Usuário de teste', :email, 'hash', :role)
                RETURNING id
                """)
                .param("email", email)
                .param("role", role)
                .query(Long.class)
                .single();
    }

    private long insertProduct(Map<String, Object> overrides) {
        var values = new HashMap<String, Object>(Map.of(
                "sku", "SKU-" + suffix(),
                "name", "Produto de teste",
                "unit", "UN",
                "min_quantity", 0));
        values.putAll(overrides);
        return jdbc.sql("""
                INSERT INTO products (sku, name, unit, min_quantity)
                VALUES (:sku, :name, :unit, :min_quantity)
                RETURNING id
                """)
                .params(values)
                .query(Long.class)
                .single();
    }

    private long insertMovement(Map<String, Object> overrides) {
        var values = new HashMap<String, Object>();
        values.put("product_id", insertProduct(Map.of()));
        values.put("type", "INBOUND");
        values.put("reason", "PURCHASE");
        values.put("quantity_delta", 5);
        values.put("balance_before", 0);
        values.put("balance_after", 5);
        values.put("counted_quantity", null);
        values.put("unit_cost", 10);
        values.put("notes", null);
        values.put("idempotency_key", UUID.randomUUID().toString());
        values.put("request_hash", "a".repeat(64));
        values.put("created_by", overrides.containsKey("created_by") ? null : insertUser(uniqueEmail(), "OPERATOR"));
        values.putAll(overrides);
        if (!overrides.containsKey("supplier_id")) {
            var reason = values.get("reason");
            var needsSupplier = "PURCHASE".equals(reason) || "RETURN_TO_SUPPLIER".equals(reason);
            values.put("supplier_id", needsSupplier ? insertSupplier(Map.of()) : null);
        }
        return jdbc.sql("""
                INSERT INTO stock_movements (product_id, type, reason, quantity_delta, balance_before, balance_after,
                    counted_quantity, unit_cost, notes, idempotency_key, request_hash, created_by, supplier_id)
                VALUES (:product_id, :type, :reason, :quantity_delta, :balance_before, :balance_after,
                    :counted_quantity, :unit_cost, :notes, :idempotency_key, :request_hash, :created_by, :supplier_id)
                RETURNING id
                """)
                .params(values)
                .query(Long.class)
                .single();
    }

    private static Map<String, Object> validAdjustment() {
        return nullCost(Map.of(
                "type", "ADJUSTMENT",
                "reason", "INVENTORY_COUNT",
                "quantity_delta", -3,
                "balance_before", 20,
                "balance_after", 17,
                "counted_quantity", 17,
                "notes", "contagem semanal da prateleira"));
    }

    private static Map<String, Object> nullCost(Map<String, Object> values) {
        var copy = new HashMap<>(values);
        copy.put("unit_cost", null);
        return copy;
    }

    private static String uniqueEmail() {
        return "teste-" + suffix() + "@stockflow.local";
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
