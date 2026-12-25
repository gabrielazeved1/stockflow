package com.stockflow.inventory.internal;

import com.stockflow.catalog.UnitOfMeasure;
import com.stockflow.shared.PageResponse;
import java.sql.ResultSet;
import java.sql.SQLException;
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
            SELECT p.id, p.sku, p.name, p.unit, b.quantity, p.min_quantity, b.updated_at,
                   b.quantity < p.min_quantity AS below_minimum
            FROM inventory_balances b JOIN products p ON p.id = b.product_id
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
            params.put("pattern", "%" + escapeLike(q.strip()) + "%");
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

    private static String where(List<String> conditions) {
        return conditions.isEmpty() ? "" : "WHERE " + String.join(" AND ", conditions);
    }

    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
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
                rs.getTimestamp("updated_at").toInstant());
    }
}
