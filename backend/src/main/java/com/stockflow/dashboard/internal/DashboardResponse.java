package com.stockflow.dashboard.internal;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.stockflow.inventory.MovementReason;
import com.stockflow.inventory.MovementType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Schema(requiredProperties = {"period", "activeProducts", "stockValue", "lowStock", "latestMovements", "topProducts",
        "movementSummary"})
record DashboardResponse(
        @Schema(description = "Período usado no top 10 e no resumo") Period period,
        @Schema(description = "Quantidade de produtos ativos", example = "1284") long activeProducts,
        @Schema(description = "Valor estimado do estoque") StockValue stockValue,
        @Schema(description = "Produtos ativos abaixo da quantidade mínima") LowStock lowStock,
        @Schema(description = "As 10 movimentações mais recentes, independentes do período")
        List<LatestMovement> latestMovements,
        @Schema(description = "Os 10 produtos com mais movimentações no período") List<TopProduct> topProducts,
        @Schema(description = "Uma linha por motivo de movimentação, sempre as 8, na ordem dos motivos")
        List<SummaryRow> movementSummary) {

    DashboardResponse {
        latestMovements = List.copyOf(latestMovements);
        topProducts = List.copyOf(topProducts);
        movementSummary = List.copyOf(movementSummary);
    }

    @Schema(requiredProperties = {"from", "to"})
    record Period(
            @Schema(description = "Início do período, inclusivo", example = "2026-11-26T00:00:00Z") Instant from,
            @Schema(description = "Fim do período, exclusivo", example = "2026-12-26T00:00:00Z") Instant to) {
    }

    @Schema(requiredProperties = {"amount", "label", "productsWithoutCost"})
    record StockValue(
            @Schema(description = "Soma de saldo vezes custo dos produtos ativos com custo, em 4 casas decimais",
                    example = "152340.5") BigDecimal amount,
            @Schema(description = "Rótulo que lembra que o valor usa o custo de cadastro",
                    example = "valor estimado (custo de cadastro)") String label,
            @Schema(description = "Produtos ativos com saldo e sem custo, que não entram no valor", example = "12")
            long productsWithoutCost) {
    }

    @Schema(requiredProperties = {"total", "items"})
    record LowStock(
            @Schema(description = "Quantos produtos ativos estão abaixo do mínimo", example = "37") long total,
            @Schema(description = "Os 10 de maior falta. A lista completa está em GET /api/v1/inventory?belowMinimum=true")
            List<LowStockItem> items) {

        LowStock {
            items = List.copyOf(items);
        }
    }

    @Schema(requiredProperties = {"productId", "sku", "name", "balance", "minQuantity", "shortfall"})
    record LowStockItem(
            @Schema(description = "Identificador do produto", example = "42") long productId,
            @Schema(description = "SKU do produto", example = "CAF-001") String sku,
            @Schema(description = "Nome do produto", example = "Café torrado 500 g") String name,
            @Schema(description = "Saldo atual", example = "4") BigDecimal balance,
            @Schema(description = "Quantidade mínima", example = "10") BigDecimal minQuantity,
            @Schema(description = "Quanto falta para o mínimo", example = "6") BigDecimal shortfall) {
    }

    @Schema(requiredProperties = {"id", "productId", "sku", "productName", "type", "reason", "quantityDelta",
            "balanceBefore", "balanceAfter", "createdBy", "createdByName", "occurredAt"})
    record LatestMovement(
            @Schema(description = "Identificador da movimentação", example = "1001") long id,
            @Schema(description = "Produto movimentado", example = "42") long productId,
            @Schema(description = "SKU do produto", example = "CAF-001") String sku,
            @Schema(description = "Nome atual do produto", example = "Café torrado 500 g") String productName,
            @Schema(description = "Tipo: INBOUND, OUTBOUND ou ADJUSTMENT", example = "OUTBOUND") MovementType type,
            @Schema(description = "Motivo da movimentação", example = "SALE") MovementReason reason,
            @Schema(description = "Variação do saldo, negativa nas saídas", example = "-2") BigDecimal quantityDelta,
            @Schema(description = "Saldo antes", example = "6") BigDecimal balanceBefore,
            @Schema(description = "Saldo depois", example = "4") BigDecimal balanceAfter,
            @Schema(description = "Usuário que registrou", example = "7") long createdBy,
            @Schema(description = "Nome atual de quem registrou", example = "Ana Souza") String createdByName,
            @Schema(description = "Quando ocorreu", example = "2026-12-26T12:00:00Z") Instant occurredAt) {
    }

    @Schema(requiredProperties = {"productId", "sku", "name", "active", "movements"})
    record TopProduct(
            @Schema(description = "Identificador do produto", example = "42") long productId,
            @Schema(description = "SKU do produto", example = "CAF-001") String sku,
            @Schema(description = "Nome do produto", example = "Café torrado 500 g") String name,
            @Schema(description = "Falso quando o produto foi inativado depois de se movimentar", example = "true") boolean active,
            @Schema(description = "Quantas movimentações teve no período", example = "58") long movements) {
    }

    // increased e decreased só existem na contagem de inventário, nas demais linhas ficam fora do json
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(requiredProperties = {"type", "reason", "movements", "quantity"})
    record SummaryRow(
            @Schema(description = "Tipo do motivo", example = "OUTBOUND") MovementType type,
            @Schema(description = "Motivo da movimentação", example = "SALE") MovementReason reason,
            @Schema(description = "Quantas movimentações teve no período", example = "214") long movements,
            @Schema(description = "Soma das quantidades em módulo, somando também as saídas", example = "913") BigDecimal quantity,
            @Schema(description = "Só no ajuste (INVENTORY_COUNT): soma dos acréscimos", example = "30") BigDecimal increased,
            @Schema(description = "Só no ajuste (INVENTORY_COUNT): soma das reduções, em módulo", example = "12") BigDecimal decreased) {
    }
}
