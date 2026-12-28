package com.stockflow.dashboard.internal;

import com.stockflow.dashboard.internal.DashboardResponse.LatestMovement;
import com.stockflow.dashboard.internal.DashboardResponse.LowStock;
import com.stockflow.dashboard.internal.DashboardResponse.LowStockItem;
import com.stockflow.dashboard.internal.DashboardResponse.Period;
import com.stockflow.dashboard.internal.DashboardResponse.StockValue;
import com.stockflow.dashboard.internal.DashboardResponse.SummaryRow;
import com.stockflow.dashboard.internal.DashboardResponse.TopProduct;
import com.stockflow.inventory.MovementReason;
import com.stockflow.inventory.MovementType;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
class DashboardQueries {

    private static final String STOCK_VALUE_LABEL = "valor estimado (custo de cadastro)";
    private static final int LIST_SIZE = 10;

    private final JdbcClient jdbc;

    DashboardQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // um único instantâneo para os seis indicadores, senão saldo e movimentações poderiam discordar entre si (CT-15)
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DashboardResponse read(DashboardPeriod period) {
        var from = OffsetDateTime.ofInstant(period.from(), ZoneOffset.UTC);
        var to = OffsetDateTime.ofInstant(period.to(), ZoneOffset.UTC);
        return new DashboardResponse(
                new Period(period.from(), period.to()),
                activeProducts(),
                stockValue(),
                lowStock(),
                latestMovements(),
                topProducts(from, to),
                movementSummary(from, to));
    }

    private long activeProducts() {
        return jdbc.sql("SELECT count(*) FROM products WHERE active").query(Long.class).single();
    }

    private StockValue stockValue() {
        var amount = jdbc.sql("""
                SELECT round(coalesce(sum(b.quantity * p.cost_price), 0), 4)
                FROM inventory_balances b JOIN products p ON p.id = b.product_id
                WHERE p.active AND p.cost_price IS NOT NULL
                """).query(BigDecimal.class).single();
        var withoutCost = jdbc.sql("""
                SELECT count(*)
                FROM inventory_balances b JOIN products p ON p.id = b.product_id
                WHERE p.active AND p.cost_price IS NULL AND b.quantity > 0
                """).query(Long.class).single();
        return new StockValue(amount, STOCK_VALUE_LABEL, withoutCost);
    }

    private LowStock lowStock() {
        var total = jdbc.sql("""
                SELECT count(*)
                FROM inventory_balances b JOIN products p ON p.id = b.product_id
                WHERE p.active AND b.quantity < p.min_quantity
                """).query(Long.class).single();
        var items = jdbc.sql("""
                SELECT p.id, p.sku, p.name, b.quantity, p.min_quantity, p.min_quantity - b.quantity AS shortfall
                FROM inventory_balances b JOIN products p ON p.id = b.product_id
                WHERE p.active AND b.quantity < p.min_quantity
                ORDER BY shortfall DESC, p.sku
                LIMIT :limit
                """)
                .param("limit", LIST_SIZE)
                .query((rs, row) -> new LowStockItem(rs.getLong("id"), rs.getString("sku"), rs.getString("name"),
                        rs.getBigDecimal("quantity"), rs.getBigDecimal("min_quantity"), rs.getBigDecimal("shortfall")))
                .list();
        return new LowStock(total, items);
    }

    private List<LatestMovement> latestMovements() {
        return jdbc.sql("""
                SELECT m.id, m.product_id, p.sku, p.name AS product_name, m.type, m.reason, m.quantity_delta,
                       m.balance_before, m.balance_after, m.created_by, u.name AS created_by_name, m.occurred_at
                FROM stock_movements m
                JOIN products p ON p.id = m.product_id
                JOIN users u ON u.id = m.created_by
                ORDER BY m.occurred_at DESC, m.id DESC
                LIMIT :limit
                """)
                .param("limit", LIST_SIZE)
                .query((rs, row) -> new LatestMovement(rs.getLong("id"), rs.getLong("product_id"),
                        rs.getString("sku"), rs.getString("product_name"), MovementType.valueOf(rs.getString("type")),
                        MovementReason.valueOf(rs.getString("reason")), rs.getBigDecimal("quantity_delta"),
                        rs.getBigDecimal("balance_before"), rs.getBigDecimal("balance_after"),
                        rs.getLong("created_by"), rs.getString("created_by_name"),
                        rs.getTimestamp("occurred_at").toInstant()))
                .list();
    }

    // período semiaberto: from inclusivo e to exclusivo
    private List<TopProduct> topProducts(OffsetDateTime from, OffsetDateTime to) {
        return jdbc.sql("""
                SELECT p.id, p.sku, p.name, p.active, count(*) AS movements
                FROM stock_movements m JOIN products p ON p.id = m.product_id
                WHERE m.occurred_at >= :from AND m.occurred_at < :to
                GROUP BY p.id
                ORDER BY movements DESC, p.sku
                LIMIT :limit
                """)
                .param("from", from)
                .param("to", to)
                .param("limit", LIST_SIZE)
                .query((rs, row) -> new TopProduct(rs.getLong("id"), rs.getString("sku"), rs.getString("name"),
                        rs.getBoolean("active"), rs.getLong("movements")))
                .list();
    }

    // sempre uma linha por motivo, na ordem do enum, para o painel não mudar de forma com o período
    private List<SummaryRow> movementSummary(OffsetDateTime from, OffsetDateTime to) {
        var found = new EnumMap<MovementReason, SummaryRow>(MovementReason.class);
        jdbc.sql("""
                SELECT m.reason, count(*) AS movements, sum(abs(m.quantity_delta)) AS quantity,
                       coalesce(sum(m.quantity_delta) FILTER (WHERE m.quantity_delta > 0), 0) AS increased,
                       coalesce(-sum(m.quantity_delta) FILTER (WHERE m.quantity_delta < 0), 0) AS decreased
                FROM stock_movements m
                WHERE m.occurred_at >= :from AND m.occurred_at < :to
                GROUP BY m.reason
                """)
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> {
                    var reason = MovementReason.valueOf(rs.getString("reason"));
                    var adjustment = reason.type() == MovementType.ADJUSTMENT;
                    return new SummaryRow(reason.type(), reason, rs.getLong("movements"), rs.getBigDecimal("quantity"),
                            adjustment ? rs.getBigDecimal("increased") : null,
                            adjustment ? rs.getBigDecimal("decreased") : null);
                })
                .list()
                .forEach(row -> found.put(row.reason(), row));

        return Arrays.stream(MovementReason.values())
                .map(reason -> found.getOrDefault(reason, emptyRow(reason)))
                .toList();
    }

    private static SummaryRow emptyRow(MovementReason reason) {
        var adjustment = reason.type() == MovementType.ADJUSTMENT;
        return new SummaryRow(reason.type(), reason, 0, BigDecimal.ZERO,
                adjustment ? BigDecimal.ZERO : null, adjustment ? BigDecimal.ZERO : null);
    }
}
