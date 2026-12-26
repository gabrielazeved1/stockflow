package com.stockflow.inventory.internal;

import com.stockflow.inventory.MovementReason;
import com.stockflow.inventory.MovementType;
import java.math.BigDecimal;
import java.time.Instant;

record MovementRecord(
        long id,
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
        Instant occurredAt,
        Long supplierId) {
}
