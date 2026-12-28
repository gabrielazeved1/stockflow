package com.stockflow.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestTokens;
import com.stockflow.support.TestUsers;
import com.stockflow.support.TestUsers.TestUser;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// o banco é compartilhado entre as classes de teste, então os indicadores atuais são conferidos por diferença
// e os indicadores de período e as últimas movimentações usam datas isoladas (anos 2001 e 2100)
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class DashboardControllerTests {

    private static final String URI = "/api/v1/dashboard";
    private static final String WINDOW_2001 = "?from=2001-01-01T00:00:00Z&to=2002-01-01T00:00:00Z";
    private static final Instant JAN_2001 = Instant.parse("2001-01-01T00:00:00Z");
    private static final Instant JAN_2100 = Instant.parse("2100-01-01T00:00:00Z");
    private static final String LABEL = "valor estimado (custo de cadastro)";
    private static final List<String> REASONS_IN_ENUM_ORDER = List.of("PURCHASE", "CUSTOMER_RETURN", "SALE", "LOSS",
            "DAMAGE", "INTERNAL_USE", "RETURN_TO_SUPPLIER", "INVENTORY_COUNT");

    private final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TestTokens tokens;

    private TestUsers users;
    private TestUser manager;

    @BeforeEach
    void setUp() {
        users = new TestUsers(jdbc);
        manager = users.manager();
    }

    @Test
    void shouldReturnEveryIndicatorForManager() {
        var body = read("");

        assertThat(body.propertyNames()).containsExactlyInAnyOrder("period", "activeProducts", "stockValue",
                "lowStock", "latestMovements", "topProducts", "movementSummary");
    }

    @Test
    void shouldReturnEveryIndicatorForAdmin() {
        var result = mvc.get().uri(URI).with(tokens.bearer(users.admin())).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.movementSummary").asArray().hasSize(8);
    }

    @Test
    void shouldRejectOperator() {
        var result = mvc.get().uri(URI).with(tokens.bearer(users.operator())).exchange();

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/forbidden");
    }

    @Test
    void shouldRejectMissingToken() {
        var result = mvc.get().uri(URI).exchange();

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/unauthorized");
    }

    @Test
    void shouldCountActiveProductsAndSumStockValueFromCostPrice() {
        var before = read("");
        var exactBefore = exactStockValue();

        product(true, "10", "5", "0");
        product(true, null, "3", "0");
        product(false, "10", "0", "0");

        var after = read("");
        assertThat(after.get("activeProducts").longValue() - before.get("activeProducts").longValue()).isEqualTo(2);
        assertThat(amount(after)).isEqualByComparingTo(exactBefore.add(new BigDecimal("50")).setScale(4));
        assertThat(withoutCost(after) - withoutCost(before)).isEqualTo(1);
    }

    @Test
    void shouldLabelStockValueAsEstimate() {
        assertThat(read("").get("stockValue").get("label").asString()).isEqualTo(LABEL);
    }

    @Test
    void shouldNotCountActiveProductWithoutCostAndWithoutBalance() {
        var before = read("");

        product(true, null, "0", "0");

        assertThat(withoutCost(read(""))).isEqualTo(withoutCost(before));
    }

    @Test
    void shouldNeverSumInactiveProducts() {
        var before = read("");
        var exactBefore = exactStockValue();

        product(false, "10", "9", "0");

        var after = read("");
        assertThat(amount(after)).isEqualByComparingTo(exactBefore.setScale(4, RoundingMode.HALF_UP));
        assertThat(withoutCost(after)).isEqualTo(withoutCost(before));
    }

    @Test
    void shouldRoundStockValueUpToFourDecimalsWhenHalfwayOrMore() {
        var exactBefore = exactStockValue();

        product(true, "0.0500", "0.001", "0");

        assertThat(amount(read(""))).isEqualByComparingTo(
                exactBefore.add(new BigDecimal("0.00005")).setScale(4, RoundingMode.HALF_UP));
    }

    @Test
    void shouldRoundStockValueDownToFourDecimalsWhenBelowHalf() {
        var exactBefore = exactStockValue();

        product(true, "0.0004", "0.001", "0");

        assertThat(amount(read(""))).isEqualByComparingTo(
                exactBefore.add(new BigDecimal("0.0000004")).setScale(4, RoundingMode.HALF_UP));
    }

    @Test
    void shouldRoundOnlyOnceAfterSummingAllProducts() {
        var exactBefore = exactStockValue();

        product(true, "0.0400", "0.001", "0");
        product(true, "0.0400", "0.001", "0");

        assertThat(amount(read(""))).isEqualByComparingTo(
                exactBefore.add(new BigDecimal("0.00008")).setScale(4, RoundingMode.HALF_UP));
    }

    @Test
    void shouldCountOnlyActiveProductsBelowTheirMinimumAsLowStock() {
        var before = read("").get("lowStock").get("total").longValue();

        product(true, null, "4", "5");
        product(true, null, "5", "5");
        product(true, null, "0", "0");
        product(false, null, "1", "5");

        assertThat(read("").get("lowStock").get("total").longValue() - before).isEqualTo(1);
    }

    @Test
    void shouldListTenLargestShortfallsOfTheLowStockTotal() {
        var before = read("").get("lowStock").get("total").longValue();
        var skus = new ArrayList<String>();
        for (var balance = 0; balance < 12; balance++) {
            skus.add(sku(product(true, null, String.valueOf(balance), "1000000")));
        }

        var lowStock = read("").get("lowStock");

        assertThat(lowStock.get("total").longValue() - before).isEqualTo(12);
        assertThat(lowStock.get("items")).hasSize(10);
        assertThat(texts(lowStock.get("items"), "sku")).containsExactlyElementsOf(skus.subList(0, 10));
    }

    @Test
    void shouldDescribeEachLowStockItemWithItsShortfall() {
        var id = product(true, null, "7.5", "1000000");

        var item = read("").get("lowStock").get("items").get(0);

        assertThat(item.get("productId").longValue()).isEqualTo(id);
        assertThat(item.get("sku").asString()).isEqualTo(sku(id));
        assertThat(item.get("name").asString()).isEqualTo("Produto de teste");
        assertThat(item.get("balance").decimalValue()).isEqualByComparingTo("7.5");
        assertThat(item.get("minQuantity").decimalValue()).isEqualByComparingTo("1000000");
        assertThat(item.get("shortfall").decimalValue()).isEqualByComparingTo("999992.5");
    }

    @Test
    void shouldBreakShortfallTiesBySku() {
        var second = product(true, null, "0", "5000000", "ZZB");
        var first = product(true, null, "0", "5000000", "ZZA");

        var items = read("").get("lowStock").get("items");

        assertThat(items.get(0).get("productId").longValue()).isEqualTo(first);
        assertThat(items.get(1).get("productId").longValue()).isEqualTo(second);
    }

    @Test
    void shouldListTenLatestMovementsNewestFirst() {
        var product = product(true, null, "0", "0");
        var ids = new ArrayList<Long>();
        for (var hour = 0; hour < 12; hour++) {
            ids.add(inbound(product, hour, JAN_2100.plus(Duration.ofHours(hour))));
        }

        var latest = read("").get("latestMovements");

        assertThat(latest).hasSize(10);
        assertThat(longs(latest, "id")).containsExactly(ids.get(11), ids.get(10), ids.get(9), ids.get(8), ids.get(7),
                ids.get(6), ids.get(5), ids.get(4), ids.get(3), ids.get(2));
    }

    @Test
    void shouldDescribeEachLatestMovement() {
        var product = product(true, null, "0", "0");
        var id = inbound(product, 4, JAN_2100);

        var movement = read("").get("latestMovements").get(0);

        assertThat(movement.get("id").longValue()).isEqualTo(id);
        assertThat(movement.get("productId").longValue()).isEqualTo(product);
        assertThat(movement.get("sku").asString()).isEqualTo(sku(product));
        assertThat(movement.get("type").asString()).isEqualTo("INBOUND");
        assertThat(movement.get("reason").asString()).isEqualTo("CUSTOMER_RETURN");
        assertThat(movement.get("quantityDelta").decimalValue()).isEqualByComparingTo("1");
        assertThat(movement.get("balanceBefore").decimalValue()).isEqualByComparingTo("4");
        assertThat(movement.get("balanceAfter").decimalValue()).isEqualByComparingTo("5");
        assertThat(movement.get("createdBy").longValue()).isEqualTo(manager.id());
        assertThat(Instant.parse(movement.get("occurredAt").asString())).isEqualTo(JAN_2100);
    }

    @Test
    void shouldNameProductAndCurrentNameOfAuthorInLatestMovements() {
        var product = product(true, null, "0", "0");
        inbound(product, 4, JAN_2100);
        jdbc.sql("UPDATE products SET name = 'Café do painel' WHERE id = :id").param("id", product).update();
        jdbc.sql("UPDATE users SET name = 'Gerente renomeado' WHERE id = :id").param("id", manager.id()).update();

        var movement = read("").get("latestMovements").get(0);

        assertThat(movement.get("productName").asString()).isEqualTo("Café do painel");
        assertThat(movement.get("createdByName").asString()).isEqualTo("Gerente renomeado");
    }

    @Test
    void shouldKeepLatestMovementsIndependentOfThePeriod() {
        var product = product(true, null, "0", "0");
        inbound(product, 0, JAN_2100);

        assertThat(read(WINDOW_2001).get("latestMovements")).isEqualTo(read("").get("latestMovements"));
    }

    @Test
    void shouldBreakLatestMovementTiesByDescendingId() {
        var product = product(true, null, "0", "0");
        var older = inbound(product, 0, JAN_2100);
        var newer = inbound(product, 1, JAN_2100);

        var latest = read("").get("latestMovements");

        assertThat(latest.get(0).get("id").longValue()).isEqualTo(newer);
        assertThat(latest.get(1).get("id").longValue()).isEqualTo(older);
    }

    @Test
    void shouldRankTopProductsByMovementCountThenSku() {
        var secondOfTie = product(true, null, "0", "0", "TOPB");
        var firstOfTie = product(true, null, "0", "0", "TOPA");
        var busiest = product(true, null, "0", "0", "TOPZ");
        movements(busiest, 5);
        movements(secondOfTie, 3);
        movements(firstOfTie, 3);

        var top = read(WINDOW_2001).get("topProducts");

        assertThat(longs(top, "productId")).containsExactly(busiest, firstOfTie, secondOfTie);
        assertThat(longs(top, "movements")).containsExactly(5L, 3L, 3L);
    }

    @Test
    void shouldIncludeMovementAtStartAndExcludeMovementAtEndOfPeriod() {
        var atStart = product(true, null, "0", "0");
        var atEnd = product(true, null, "0", "0");
        var outside = product(true, null, "0", "0");
        inbound(atStart, 0, Instant.parse("2001-03-01T00:00:00Z"));
        inbound(atEnd, 0, Instant.parse("2001-03-02T00:00:00Z"));
        inbound(outside, 0, Instant.parse("2001-03-01T00:00:00Z").minusSeconds(1));

        var top = read("?from=2001-03-01T00:00:00Z&to=2001-03-02T00:00:00Z").get("topProducts");

        assertThat(longs(top, "productId")).containsExactly(atStart);
    }

    @Test
    void shouldShowProductInactivatedAfterMovingAsInactive() {
        var product = product(false, null, "0", "0");
        inbound(product, 0, JAN_2001.plusSeconds(60));

        var top = read(WINDOW_2001).get("topProducts").get(0);

        assertThat(top.get("productId").longValue()).isEqualTo(product);
        assertThat(top.get("active").booleanValue()).isFalse();
        assertThat(top.get("sku").asString()).isEqualTo(sku(product));
        assertThat(top.get("name").asString()).isEqualTo("Produto de teste");
    }

    @Test
    void shouldListAtMostTenTopProducts() {
        for (var i = 0; i < 12; i++) {
            inbound(product(true, null, "0", "0"), 0, JAN_2001.plusSeconds(60));
        }

        assertThat(read(WINDOW_2001).get("topProducts")).hasSize(10);
    }

    @Test
    void shouldReturnEmptyTopAndZeroedSummaryWhenPeriodHasNoMovements() {
        var body = read(WINDOW_2001);

        assertThat(body.get("topProducts")).isEmpty();
        assertThat(body.get("movementSummary")).hasSize(8);
        body.get("movementSummary").forEach(row -> {
            assertThat(row.get("movements").longValue()).isZero();
            assertThat(row.get("quantity").decimalValue()).isEqualByComparingTo("0");
        });
    }

    @Test
    void shouldSummarizeMovementsByTypeAndReasonInEnumOrder() {
        var product = product(true, null, "0", "0");
        var supplier = supplier();
        var at = JAN_2001.plusSeconds(60);
        movement(product, "INBOUND", "PURCHASE", "10", "0", at, supplier);
        movement(product, "OUTBOUND", "SALE", "-4", "10", at.plusSeconds(1), null);
        movement(product, "ADJUSTMENT", "INVENTORY_COUNT", "3", "6", at.plusSeconds(2), null);
        movement(product, "ADJUSTMENT", "INVENTORY_COUNT", "-2", "9", at.plusSeconds(3), null);

        var summary = read(WINDOW_2001).get("movementSummary");

        assertThat(texts(summary, "reason")).containsExactlyElementsOf(REASONS_IN_ENUM_ORDER);
        assertThat(summary.get(0).get("type").asString()).isEqualTo("INBOUND");
        assertThat(summary.get(0).get("movements").longValue()).isEqualTo(1);
        assertThat(summary.get(0).get("quantity").decimalValue()).isEqualByComparingTo("10");
        assertThat(summary.get(2).get("type").asString()).isEqualTo("OUTBOUND");
        assertThat(summary.get(2).get("movements").longValue()).isEqualTo(1);
        assertThat(summary.get(2).get("quantity").decimalValue()).isEqualByComparingTo("4");
        var count = summary.get(7);
        assertThat(count.get("type").asString()).isEqualTo("ADJUSTMENT");
        assertThat(count.get("movements").longValue()).isEqualTo(2);
        assertThat(count.get("quantity").decimalValue()).isEqualByComparingTo("5");
        assertThat(count.get("increased").decimalValue()).isEqualByComparingTo("3");
        assertThat(count.get("decreased").decimalValue()).isEqualByComparingTo("2");
    }

    @Test
    void shouldOmitIncreasedAndDecreasedOutsideInventoryCount() {
        var summary = read(WINDOW_2001).get("movementSummary");

        for (var row = 0; row < 7; row++) {
            assertThat(summary.get(row).has("increased")).isFalse();
            assertThat(summary.get(row).has("decreased")).isFalse();
        }
        assertThat(summary.get(7).get("increased").decimalValue()).isEqualByComparingTo("0");
        assertThat(summary.get(7).get("decreased").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void shouldDefaultToTheLastThirtyDays() {
        var period = read("").get("period");

        var from = Instant.parse(period.get("from").asString());
        var to = Instant.parse(period.get("to").asString());
        assertThat(Duration.between(to, Instant.now())).isBetween(Duration.ZERO, Duration.ofSeconds(10));
        assertThat(Duration.between(from, to)).isEqualTo(Duration.ofDays(30));
    }

    @Test
    void shouldEchoTheGivenBounds() {
        var onlyFrom = read("?from=2026-12-01T00:00:00Z").get("period");
        assertThat(onlyFrom.get("from").asString()).isEqualTo("2026-12-01T00:00:00Z");
        assertThat(Instant.parse(onlyFrom.get("to").asString())).isAfter(Instant.parse("2026-12-01T00:00:00Z"));

        var onlyTo = read("?to=2026-06-30T00:00:00Z").get("period");
        assertThat(onlyTo.get("to").asString()).isEqualTo("2026-06-30T00:00:00Z");
        assertThat(Instant.parse(onlyTo.get("from").asString()))
                .isEqualTo(Instant.parse("2026-06-30T00:00:00Z").minus(Duration.ofDays(30)));

        var both = read("?from=2026-11-01T00:00:00Z&to=2026-11-15T00:00:00Z").get("period");
        assertThat(both.get("from").asString()).isEqualTo("2026-11-01T00:00:00Z");
        assertThat(both.get("to").asString()).isEqualTo("2026-11-15T00:00:00Z");
    }

    @Test
    void shouldAcceptFuturePeriodAsEmpty() {
        var body = read("?from=2300-01-01T00:00:00Z&to=2300-02-01T00:00:00Z");

        assertThat(body.get("topProducts")).isEmpty();
        body.get("movementSummary").forEach(row -> assertThat(row.get("movements").longValue()).isZero());
    }

    @Test
    void shouldAcceptStartEqualToEndAsEmptyPeriod() {
        var body = read("?from=2001-03-01T00:00:00Z&to=2001-03-01T00:00:00Z");

        assertThat(body.get("topProducts")).isEmpty();
        body.get("movementSummary").forEach(row -> assertThat(row.get("movements").longValue()).isZero());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidPeriods")
    void shouldRejectInvalidPeriodOnTheFromField(String query) {
        var result = mvc.get().uri(URI + query).with(tokens.bearer(manager)).exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation-error");
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("from");
    }

    @Test
    void shouldNotChangeAnythingWhenQueried() {
        var movements = count("stock_movements");
        var audits = count("audit_logs");
        var balances = jdbc.sql("SELECT coalesce(sum(quantity), 0) FROM inventory_balances")
                .query(BigDecimal.class).single();

        read("");
        read(WINDOW_2001);

        assertThat(count("stock_movements")).isEqualTo(movements);
        assertThat(count("audit_logs")).isEqualTo(audits);
        assertThat(jdbc.sql("SELECT coalesce(sum(quantity), 0) FROM inventory_balances")
                .query(BigDecimal.class).single()).isEqualByComparingTo(balances);
    }

    static Stream<String> invalidPeriods() {
        return Stream.of(
                "?from=2026-12-02T00:00:00Z&to=2026-12-01T00:00:00Z",
                "?from=ontem",
                "?from=2024-01-01T00:00:00Z&to=2025-01-02T00:00:00Z");
    }

    private JsonNode read(String query) {
        var result = mvc.get().uri(URI + query).with(tokens.bearer(manager)).exchange();
        assertThat(result).hasStatusOk();
        return json.readTree(new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8));
    }

    private BigDecimal exactStockValue() {
        return jdbc.sql("""
                SELECT coalesce(sum(b.quantity * p.cost_price), 0)
                FROM inventory_balances b JOIN products p ON p.id = b.product_id
                WHERE p.active AND p.cost_price IS NOT NULL
                """).query(BigDecimal.class).single();
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    private static BigDecimal amount(JsonNode body) {
        return body.get("stockValue").get("amount").decimalValue();
    }

    private static long withoutCost(JsonNode body) {
        return body.get("stockValue").get("productsWithoutCost").longValue();
    }

    private static List<String> texts(JsonNode array, String field) {
        return array.valueStream().map(item -> item.get(field).asString()).toList();
    }

    private static List<Long> longs(JsonNode array, String field) {
        return array.valueStream().map(item -> item.get(field).longValue()).toList();
    }

    private String sku(long productId) {
        return jdbc.sql("SELECT sku FROM products WHERE id = :id").param("id", productId).query(String.class).single();
    }

    private long product(boolean active, String costPrice, String balance, String minQuantity) {
        return product(active, costPrice, balance, minQuantity, "DSH");
    }

    private long product(boolean active, String costPrice, String balance, String minQuantity, String skuPrefix) {
        var id = jdbc.sql("""
                INSERT INTO products (sku, name, unit, min_quantity, active, cost_price)
                VALUES (:sku, 'Produto de teste', 'UN', :min, :active, :cost)
                RETURNING id
                """)
                .param("sku", skuPrefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .param("min", new BigDecimal(minQuantity))
                .param("active", active)
                .param("cost", costPrice == null ? null : new BigDecimal(costPrice), Types.NUMERIC)
                .query(Long.class).single();
        jdbc.sql("INSERT INTO inventory_balances (product_id, quantity) VALUES (:id, :quantity)")
                .param("id", id).param("quantity", new BigDecimal(balance)).update();
        return id;
    }

    private long supplier() {
        return jdbc.sql("INSERT INTO suppliers (legal_name) VALUES ('Fornecedor de teste') RETURNING id")
                .query(Long.class).single();
    }

    private long inbound(long productId, int balanceBefore, Instant occurredAt) {
        return movement(productId, "INBOUND", "CUSTOMER_RETURN", "1", String.valueOf(balanceBefore), occurredAt, null);
    }

    private void movements(long productId, int count) {
        for (var i = 0; i < count; i++) {
            inbound(productId, i, JAN_2001.plusSeconds(60 + i));
        }
    }

    // respeita as CHECK de stock_movements: o saldo posterior fecha a conta, ajuste leva contagem e nota e compra leva custo e fornecedor
    private long movement(long productId, String type, String reason, String delta, String balanceBefore,
            Instant occurredAt, Long supplierId) {
        var change = new BigDecimal(delta);
        var before = new BigDecimal(balanceBefore);
        var after = before.add(change);
        var adjustment = type.equals("ADJUSTMENT");
        return jdbc.sql("""
                INSERT INTO stock_movements (product_id, type, reason, quantity_delta, balance_before, balance_after,
                    counted_quantity, unit_cost, notes, idempotency_key, request_hash, created_by, occurred_at,
                    supplier_id)
                VALUES (:product, :type, :reason, :delta, :before, :after, :counted, :unitCost, :notes, :key,
                    :hash, :user, :at, :supplier)
                RETURNING id
                """)
                .param("product", productId)
                .param("type", type)
                .param("reason", reason)
                .param("delta", change)
                .param("before", before)
                .param("after", after)
                .param("counted", adjustment ? after : null, Types.NUMERIC)
                .param("unitCost", reason.equals("PURCHASE") ? BigDecimal.ONE : null, Types.NUMERIC)
                .param("notes", adjustment ? "contagem de teste" : null, Types.VARCHAR)
                .param("key", UUID.randomUUID().toString())
                .param("hash", "0".repeat(64))
                .param("user", manager.id())
                .param("at", OffsetDateTime.ofInstant(occurredAt, ZoneOffset.UTC))
                .param("supplier", supplierId, Types.BIGINT)
                .query(Long.class).single();
    }
}
