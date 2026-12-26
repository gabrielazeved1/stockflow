package com.stockflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DatabaseMigrationTests {

    @Autowired
    private JdbcClient jdbc;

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
        return jdbc.sql("""
                INSERT INTO stock_movements (product_id, type, reason, quantity_delta, balance_before, balance_after,
                    counted_quantity, unit_cost, notes, idempotency_key, request_hash, created_by)
                VALUES (:product_id, :type, :reason, :quantity_delta, :balance_before, :balance_after,
                    :counted_quantity, :unit_cost, :notes, :idempotency_key, :request_hash, :created_by)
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
