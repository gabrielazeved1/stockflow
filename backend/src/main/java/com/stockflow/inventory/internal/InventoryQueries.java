package com.stockflow.inventory.internal;

import com.stockflow.catalog.UnitOfMeasure;
import com.stockflow.inventory.MovementReason;
import com.stockflow.inventory.MovementType;
import com.stockflow.shared.LikePatterns;
import com.stockflow.shared.PageResponse;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Repository
@Transactional(readOnly = true)
class InventoryQueries {

    private static final String BALANCE_SELECT = """
            SELECT p.id, p.sku, p.name, p.unit, p.active, b.quantity, p.min_quantity, b.updated_at,
                   b.quantity < p.min_quantity AS below_minimum
            FROM inventory_balances b JOIN products p ON p.id = b.product_id
            """;

    private static final String MOVEMENT_SELECT = """
            SELECT m.*, p.sku, p.name AS product_name, u.name AS created_by_name, s.legal_name AS supplier_name
            FROM stock_movements m
            JOIN products p ON p.id = m.product_id
            JOIN users u ON u.id = m.created_by
            LEFT JOIN suppliers s ON s.id = m.supplier_id
            """;

    private final JdbcClient jdbc;

    InventoryQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<BalanceResponse> findBalance(long productId) {
        return jdbc.sql(BALANCE_SELECT + "WHERE p.id = :productId")
                .param("productId", productId)
                .query(InventoryQueries::mapBalance)
                .optional();
    }

    PageResponse<BalanceResponse> listBalances(String q, boolean belowMinimum, Pageable pageable) {
        var conditions = new ArrayList<String>();
        var params = new HashMap<String, Object>();
        if (StringUtils.hasText(q)) {
            // o lado do nome repete a expressão do índice gin para que ele seja usado
            conditions.add("(p.sku = :sku OR immutable_unaccent(lower(p.name)) LIKE immutable_unaccent(lower(:pattern)) ESCAPE '\\')");
            params.put("sku", q.strip().toUpperCase(Locale.ROOT));
            params.put("pattern", "%" + LikePatterns.escape(q.strip()) + "%");
        }
        if (belowMinimum) {
            conditions.add("p.active AND b.quantity < p.min_quantity");
        }
        var where = where(conditions);

        var total = jdbc.sql("SELECT count(*) FROM inventory_balances b JOIN products p ON p.id = b.product_id " + where)
                .params(params)
                .query(Long.class)
                .single();
        var content = jdbc.sql(BALANCE_SELECT + where + " ORDER BY p.sku LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query(InventoryQueries::mapBalance)
                .list();
        return PageResponse.of(content, pageable.getPageNumber(), pageable.getPageSize(), total);
    }

    Optional<MovementResponse> findMovement(long id) {
        return jdbc.sql(MOVEMENT_SELECT + "WHERE m.id = :id")
                .param("id", id)
                .query(InventoryQueries::mapMovement)
                .optional();
    }

    PageResponse<MovementResponse> listMovements(MovementFilter filter, Pageable pageable) {
        var conditions = new ArrayList<String>();
        var params = new HashMap<String, Object>();
        if (filter.productId() != null) {
            conditions.add("m.product_id = :productId");
            params.put("productId", filter.productId());
        }
        if (filter.type() != null) {
            conditions.add("m.type = :type");
            params.put("type", filter.type().name());
        }
        if (filter.reason() != null) {
            conditions.add("m.reason = :reason");
            params.put("reason", filter.reason().name());
        }
        if (filter.userId() != null) {
            conditions.add("m.created_by = :userId");
            params.put("userId", filter.userId());
        }
        // período semiaberto: from inclusivo e to exclusivo
        if (filter.from() != null) {
            conditions.add("m.occurred_at >= :from");
            params.put("from", OffsetDateTime.ofInstant(filter.from(), ZoneOffset.UTC));
        }
        if (filter.to() != null) {
            conditions.add("m.occurred_at < :to");
            params.put("to", OffsetDateTime.ofInstant(filter.to(), ZoneOffset.UTC));
        }
        var where = where(conditions);

        var total = jdbc.sql("SELECT count(*) FROM stock_movements m " + where)
                .params(params)
                .query(Long.class)
                .single();
        var content = jdbc.sql(MOVEMENT_SELECT + where + " ORDER BY m.occurred_at DESC, m.id DESC LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query(InventoryQueries::mapMovement)
                .list();
        return PageResponse.of(content, pageable.getPageNumber(), pageable.getPageSize(), total);
    }

    record MovementFilter(Long productId, MovementType type, MovementReason reason, Long userId, Instant from,
            Instant to) {
    }

    private static String where(List<String> conditions) {
        return conditions.isEmpty() ? "" : "WHERE " + String.join(" AND ", conditions);
    }

    private static MovementResponse mapMovement(ResultSet rs, int rowNum) throws SQLException {
        return new MovementResponse(
                rs.getLong("id"),
                rs.getLong("product_id"),
                rs.getString("sku"),
                rs.getString("product_name"),
                MovementType.valueOf(rs.getString("type")),
                MovementReason.valueOf(rs.getString("reason")),
                rs.getBigDecimal("quantity_delta"),
                rs.getBigDecimal("balance_before"),
                rs.getBigDecimal("balance_after"),
                rs.getBigDecimal("counted_quantity"),
                rs.getBigDecimal("unit_cost"),
                rs.getString("notes"),
                rs.getLong("created_by"),
                rs.getString("created_by_name"),
                rs.getTimestamp("occurred_at").toInstant(),
                rs.getObject("supplier_id", Long.class),
                rs.getString("supplier_name"));
    }

    private static BalanceResponse mapBalance(ResultSet rs, int rowNum) throws SQLException {
        return new BalanceResponse(
                rs.getLong("id"),
                rs.getString("sku"),
                rs.getString("name"),
                UnitOfMeasure.valueOf(rs.getString("unit")),
                rs.getBigDecimal("quantity"),
                rs.getBigDecimal("min_quantity"),
                rs.getBoolean("below_minimum"),
                rs.getBoolean("active"),
                rs.getTimestamp("updated_at").toInstant());
    }
}
