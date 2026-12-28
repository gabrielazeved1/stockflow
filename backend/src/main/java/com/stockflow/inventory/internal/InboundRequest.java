package com.stockflow.inventory.internal;

import com.stockflow.inventory.MovementReason;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

record InboundRequest(
        @Schema(description = "Produto que recebe a entrada", example = "42") @NotNull Long productId,
        @Schema(description = "Quantidade que entra, maior que zero. Respeita a unidade do produto", example = "10")
        @NotNull @Positive @Digits(integer = 11, fraction = 3) BigDecimal quantity,
        @Schema(description = "Motivo da entrada: PURCHASE ou CUSTOMER_RETURN", example = "PURCHASE")
        @NotNull MovementReason reason,
        @Schema(description = "Custo unitário, obrigatório em compras e proibido nos demais motivos", example = "12.5")
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal unitCost,
        @Schema(description = "Observação livre", example = "Pedido 123 recebido na doca 2") @Size(max = 500) String notes,
        @Schema(description = "Fornecedor ativo, obrigatório em compras e proibido nos demais motivos", example = "15")
        Long supplierId) {
}
