package com.stockflow.inventory.internal;

import com.stockflow.inventory.MovementReason;
import com.stockflow.inventory.MovementType;
import java.math.BigDecimal;
import java.time.Instant;

record MovementResponse(
        long id,
        long productId,
        String sku,
        MovementType type,
        MovementReason reason,
        BigDecimal quantityDelta,
        BigDecimal balanceBefore,
        BigDecimal balanceAfter,
        BigDecimal countedQuantity,
        BigDecimal unitCost,
        String notes,
        long createdBy,
        Instant occurredAt,
        Long supplierId,
        String supplierName) {

    static MovementResponse from(MovementRecord movement, String sku, String supplierName) {
        return new MovementResponse(movement.id(), movement.productId(), sku, movement.type(), movement.reason(),
                movement.quantityDelta(), movement.balanceBefore(), movement.balanceAfter(),
                movement.countedQuantity(), movement.unitCost(), movement.notes(), movement.createdBy(),
                movement.occurredAt(), movement.supplierId(), supplierName);
    }
}
