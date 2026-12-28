package com.stockflow.inventory.internal;

import com.stockflow.inventory.MovementReason;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

record OutboundRequest(
        @Schema(description = "Produto que dá saída", example = "42") @NotNull Long productId,
        @Schema(description = "Quantidade que sai, maior que zero. Respeita a unidade do produto e o saldo", example = "2")
        @NotNull @Positive @Digits(integer = 11, fraction = 3) BigDecimal quantity,
        @Schema(description = "Motivo da saída: SALE, LOSS, DAMAGE, INTERNAL_USE ou RETURN_TO_SUPPLIER",
                example = "RETURN_TO_SUPPLIER")
        @NotNull MovementReason reason,
        @Schema(description = "Observação livre", example = "Devolução de lote avariado") @Size(max = 500) String notes,
        @Schema(description = "Fornecedor ativo, obrigatório na devolução ao fornecedor e proibido nos demais motivos",
                example = "15")
        Long supplierId) {
}
