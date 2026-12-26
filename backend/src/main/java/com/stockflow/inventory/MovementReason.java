package com.stockflow.inventory;

public enum MovementReason {
    PURCHASE(MovementType.INBOUND),
    CUSTOMER_RETURN(MovementType.INBOUND),
    SALE(MovementType.OUTBOUND),
    LOSS(MovementType.OUTBOUND),
    DAMAGE(MovementType.OUTBOUND),
    INTERNAL_USE(MovementType.OUTBOUND),
    RETURN_TO_SUPPLIER(MovementType.OUTBOUND),
    INVENTORY_COUNT(MovementType.ADJUSTMENT);

    private final MovementType type;

    MovementReason(MovementType type) {
        this.type = type;
    }

    public MovementType type() {
        return type;
    }

    public boolean belongsTo(MovementType type) {
        return this.type == type;
    }

    // rn18: compra e devolução ao fornecedor sempre têm fornecedor, os demais motivos nunca
    public boolean requiresSupplier() {
        return this == PURCHASE || this == RETURN_TO_SUPPLIER;
    }
}
