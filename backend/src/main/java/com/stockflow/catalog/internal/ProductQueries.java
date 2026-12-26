package com.stockflow.catalog.internal;

import com.stockflow.catalog.UnitOfMeasure;
import com.stockflow.shared.LikePatterns;
import com.stockflow.shared.PageResponse;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Repository
@Transactional(readOnly = true)
class ProductQueries {

    private static final String SELECT = """
            SELECT id, sku, name, unit, min_quantity, description, category_id, cost_price, sale_price, active, version
            FROM products
            """;

    private final JdbcClient jdbc;

    ProductQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    PageResponse<ProductResponse> list(String q, Long categoryId, Boolean active, Pageable pageable) {
        var conditions = new ArrayList<String>();
        var params = new HashMap<String, Object>();
        if (StringUtils.hasText(q)) {
            // o lado do nome repete a expressão do índice gin para que ele seja usado
            conditions.add("(sku = :sku OR immutable_unaccent(lower(name)) LIKE immutable_unaccent(lower(:pattern)) ESCAPE '\\')");
            params.put("sku", q.strip().toUpperCase(Locale.ROOT));
            params.put("pattern", "%" + LikePatterns.escape(q.strip()) + "%");
        }
        if (categoryId != null) {
            // categoria raiz inclui as subcategorias, porque a árvore tem só dois níveis
            conditions.add("(category_id = :categoryId OR category_id IN (SELECT id FROM categories WHERE parent_id = :categoryId))");
            params.put("categoryId", categoryId);
        }
        if (active != null) {
            conditions.add("active = :active");
            params.put("active", active);
        }
        var where = conditions.isEmpty() ? "" : "WHERE " + String.join(" AND ", conditions) + " ";

        var total = jdbc.sql("SELECT count(*) FROM products " + where)
                .params(params)
                .query(Long.class)
                .single();
        var content = jdbc.sql(SELECT + where + "ORDER BY name, id LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query(ProductQueries::map)
                .list();
        return PageResponse.of(content, pageable.getPageNumber(), pageable.getPageSize(), total);
    }

    private static ProductResponse map(ResultSet rs, int rowNum) throws SQLException {
        return new ProductResponse(rs.getLong("id"), rs.getString("sku"), rs.getString("name"),
                UnitOfMeasure.valueOf(rs.getString("unit")), rs.getBigDecimal("min_quantity"),
                rs.getString("description"), rs.getObject("category_id", Long.class),
                ProductResponse.withoutTrailingZeros(rs.getBigDecimal("cost_price")),
                ProductResponse.withoutTrailingZeros(rs.getBigDecimal("sale_price")),
                rs.getBoolean("active"), rs.getLong("version"));
    }
}
