package com.stockflow.inventory.internal;

import com.stockflow.catalog.UnitOfMeasure;
import java.math.BigDecimal;
import java.time.Instant;

record BalanceResponse(
        long productId,
        String sku,
        String name,
        UnitOfMeasure unit,
        BigDecimal quantity,
        BigDecimal minQuantity,
        boolean belowMinimum,
        Instant updatedAt) {
}
