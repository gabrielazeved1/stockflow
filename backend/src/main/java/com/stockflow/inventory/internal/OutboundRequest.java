package com.stockflow.inventory.internal;

import com.stockflow.inventory.MovementReason;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

record OutboundRequest(
        @NotNull Long productId,
        @NotNull @Positive @Digits(integer = 11, fraction = 3) BigDecimal quantity,
        @NotNull MovementReason reason,
        @Size(max = 500) String notes,
        Long supplierId) {
}
