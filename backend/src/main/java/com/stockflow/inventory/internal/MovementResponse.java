package com.stockflow.inventory.internal;

import com.stockflow.inventory.MovementReason;
import com.stockflow.inventory.MovementType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

record MovementResponse(
        @Schema(description = "Identificador da movimentação", example = "1001") long id,
        @Schema(description = "Produto movimentado", example = "42") long productId,
        @Schema(description = "SKU do produto", example = "CAF-001") String sku,
        @Schema(description = "Nome do produto", example = "Café torrado 500 g") String productName,
        @Schema(description = "Tipo: INBOUND, OUTBOUND ou ADJUSTMENT", example = "INBOUND") MovementType type,
        @Schema(description = "Motivo da movimentação", example = "PURCHASE") MovementReason reason,
        @Schema(description = "Variação do saldo, negativa nas saídas", example = "10") BigDecimal quantityDelta,
        @Schema(description = "Saldo antes da movimentação", example = "5") BigDecimal balanceBefore,
        @Schema(description = "Saldo depois da movimentação", example = "15") BigDecimal balanceAfter,
        @Schema(description = "Quantidade contada, só nos ajustes", example = "15") BigDecimal countedQuantity,
        @Schema(description = "Custo unitário, só nas compras", example = "12.5") BigDecimal unitCost,
        @Schema(description = "Observação ou justificativa", example = "Pedido 123 recebido na doca 2") String notes,
        @Schema(description = "Usuário que registrou", example = "7") long createdBy,
        @Schema(description = "Nome atual de quem registrou", example = "Ana Souza") String createdByName,
        @Schema(description = "Quando ocorreu", example = "2026-12-26T12:00:00Z") Instant occurredAt,
        @Schema(description = "Fornecedor, só em compras e devoluções ao fornecedor", example = "15") Long supplierId,
        @Schema(description = "Razão social do fornecedor", example = "Distribuidora Boa Safra Ltda") String supplierName) {
}
