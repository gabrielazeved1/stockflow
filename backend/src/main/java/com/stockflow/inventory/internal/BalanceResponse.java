package com.stockflow.inventory.internal;

import com.stockflow.catalog.UnitOfMeasure;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

record BalanceResponse(
        @Schema(description = "Identificador do produto", example = "42") long productId,
        @Schema(description = "SKU do produto", example = "CAF-001") String sku,
        @Schema(description = "Nome do produto", example = "Café torrado 500 g") String name,
        @Schema(description = "Unidade de medida", example = "PCT") UnitOfMeasure unit,
        @Schema(description = "Saldo atual", example = "15") BigDecimal quantity,
        @Schema(description = "Quantidade mínima", example = "10") BigDecimal minQuantity,
        @Schema(description = "Verdadeiro quando o saldo é menor que o mínimo", example = "false") boolean belowMinimum,
        @Schema(description = "Se o produto aceita movimentações", example = "true") boolean active,
        @Schema(description = "Última alteração do saldo", example = "2026-12-26T12:00:00Z") Instant updatedAt) {
}
