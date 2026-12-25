package com.stockflow.inventory.internal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

record AdjustmentRequest(
        @NotNull Long productId,
        @NotNull @PositiveOrZero @Digits(integer = 11, fraction = 3) BigDecimal countedQuantity,
        @NotBlank @Size(min = 10, max = 500) String justification) {
}
