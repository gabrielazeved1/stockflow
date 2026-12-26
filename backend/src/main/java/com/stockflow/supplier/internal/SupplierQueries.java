package com.stockflow.supplier.internal;

import com.stockflow.shared.LikePatterns;
import com.stockflow.shared.PageResponse;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Repository
@Transactional(readOnly = true)
class SupplierQueries {

    private static final String SELECT = """
            SELECT id, legal_name, contact_name, cnpj, email, phone, street, number, complement, district, city,
                   state, zip_code, active, version
            FROM suppliers
            """;

    private final JdbcClient jdbc;

    SupplierQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    PageResponse<SupplierResponse> list(String q, Boolean active, Pageable pageable) {
        var conditions = new ArrayList<String>();
        var params = new HashMap<String, Object>();
        if (StringUtils.hasText(q)) {
            // repete a expressão do índice gin para que ele seja usado
            conditions.add("immutable_unaccent(lower(legal_name)) LIKE immutable_unaccent(lower(:pattern)) ESCAPE '\\'");
            params.put("pattern", "%" + LikePatterns.escape(q.strip()) + "%");
        }
        if (active != null) {
            conditions.add("active = :active");
            params.put("active", active);
        }
        var where = conditions.isEmpty() ? "" : "WHERE " + String.join(" AND ", conditions) + " ";

        var total = jdbc.sql("SELECT count(*) FROM suppliers " + where)
                .params(params)
                .query(Long.class)
                .single();
        var content = jdbc.sql(SELECT + where + "ORDER BY legal_name, id LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query(SupplierQueries::map)
                .list();
        return PageResponse.of(content, pageable.getPageNumber(), pageable.getPageSize(), total);
    }

    private static SupplierResponse map(ResultSet rs, int rowNum) throws SQLException {
        return new SupplierResponse(rs.getLong("id"), rs.getString("legal_name"), rs.getString("contact_name"),
                rs.getString("cnpj"), rs.getString("email"), rs.getString("phone"),
                new AddressResponse(rs.getString("street"), rs.getString("number"), rs.getString("complement"),
                        rs.getString("district"), rs.getString("city"), rs.getString("state"),
                        rs.getString("zip_code")),
                rs.getBoolean("active"), rs.getLong("version"));
    }
}
