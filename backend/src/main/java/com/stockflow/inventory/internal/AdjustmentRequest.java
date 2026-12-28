package com.stockflow.inventory.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

record AdjustmentRequest(
        @Schema(description = "Produto contado", example = "42") @NotNull Long productId,
        @Schema(description = "Quantidade contada no inventário físico, vira o novo saldo", example = "15")
        @NotNull @PositiveOrZero @Digits(integer = 11, fraction = 3) BigDecimal countedQuantity,
        @Schema(description = "Motivo do ajuste, com ao menos 10 caracteres além dos espaços",
                example = "Contagem cíclica do corredor 4")
        @NotBlank @Size(min = 10, max = 500) String justification) {
}
