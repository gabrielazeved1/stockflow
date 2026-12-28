package com.stockflow.inventory.internal;

import com.stockflow.inventory.MovementReason;
import com.stockflow.inventory.MovementType;
import java.math.BigDecimal;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class StockLedger {

    private final JdbcClient jdbc;

    StockLedger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // a condição no where torna a checagem e a escrita atômicas, vazio significa saldo insuficiente
    Optional<BigDecimal> applyDelta(long productId, BigDecimal delta) {
        return jdbc.sql("""
                UPDATE inventory_balances
                SET quantity = quantity + :delta, updated_at = now()
                WHERE product_id = :productId AND quantity + :delta >= 0
                RETURNING quantity
                """)
                .param("delta", delta)
                .param("productId", productId)
                .query(BigDecimal.class)
                .optional();
    }

    // serializa requisições com a mesma chave do mesmo usuário até o fim da transação (research R4)
    void lockIdempotencyKey(long userId, String key) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, :userId))")
                .param("key", key)
                .param("userId", userId)
                .query()
                .listOfRows();
    }

    Optional<StoredKey> findByKey(long userId, String key) {
        return jdbc.sql("""
                SELECT id, request_hash FROM stock_movements
                WHERE created_by = :userId AND idempotency_key = :key
                """)
                .param("userId", userId)
                .param("key", key)
                .query((rs, rowNum) -> new StoredKey(rs.getLong("id"), rs.getString("request_hash")))
                .optional();
    }

    // o ajuste depende do saldo lido, então trava a linha até o commit (adr-0005)
    BigDecimal lockBalance(long productId) {
        return jdbc.sql("SELECT quantity FROM inventory_balances WHERE product_id = :productId FOR UPDATE")
                .param("productId", productId)
                .query(BigDecimal.class)
                .single();
    }

    void setBalance(long productId, BigDecimal quantity) {
        jdbc.sql("UPDATE inventory_balances SET quantity = :quantity, updated_at = now() WHERE product_id = :productId")
                .param("quantity", quantity)
                .param("productId", productId)
                .update();
    }

    BigDecimal currentBalance(long productId) {
        return jdbc.sql("SELECT quantity FROM inventory_balances WHERE product_id = :productId")
                .param("productId", productId)
                .query(BigDecimal.class)
                .single();
    }

    long insertMovement(NewMovement movement) {
        // clock_timestamp() e não now(), que é o início da transação e quebraria a ordem sob disputa
        return jdbc.sql("""
                INSERT INTO stock_movements (product_id, type, reason, quantity_delta, balance_before, balance_after,
                    counted_quantity, unit_cost, notes, idempotency_key, request_hash, created_by, supplier_id,
                    occurred_at)
                VALUES (:productId, :type, :reason, :delta, :before, :after,
                    :counted, :unitCost, :notes, :idempotencyKey, :requestHash, :createdBy, :supplierId,
                    clock_timestamp())
                RETURNING id
                """)
                .param("productId", movement.productId())
                .param("type", movement.type().name())
                .param("reason", movement.reason().name())
                .param("delta", movement.quantityDelta())
                .param("before", movement.balanceBefore())
                .param("after", movement.balanceAfter())
                .param("counted", movement.countedQuantity())
                .param("unitCost", movement.unitCost())
                .param("notes", movement.notes())
                .param("idempotencyKey", movement.idempotencyKey())
                .param("requestHash", movement.requestHash())
                .param("createdBy", movement.createdBy())
                .param("supplierId", movement.supplierId())
                .query(Long.class)
                .single();
    }

    record StoredKey(long movementId, String requestHash) {
    }

    record NewMovement(
            long productId,
            MovementType type,
            MovementReason reason,
            BigDecimal quantityDelta,
            BigDecimal balanceBefore,
            BigDecimal balanceAfter,
            BigDecimal countedQuantity,
            BigDecimal unitCost,
            String notes,
            String idempotencyKey,
            String requestHash,
            long createdBy,
            Long supplierId) {
    }
}
