package com.stockflow.catalog.internal;

import com.stockflow.catalog.UnitOfMeasure;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

record ProductResponse(
        @Schema(description = "Identificador do produto", example = "42") Long id,
        @Schema(description = "Código único do produto", example = "CAF-001") String sku,
        @Schema(description = "Nome do produto", example = "Café torrado 500 g") String name,
        @Schema(description = "Unidade de medida", example = "PCT") UnitOfMeasure unit,
        @Schema(description = "Quantidade mínima em estoque", example = "10") BigDecimal minQuantity,
        @Schema(description = "Descrição livre", example = "Café torrado e moído, pacote de 500 g") String description,
        @Schema(description = "Categoria do produto", example = "3") Long categoryId,
        @Schema(description = "Preço de custo, ausente se não informado", example = "12.5") BigDecimal costPrice,
        @Schema(description = "Preço de venda, ausente se não informado", example = "18.9") BigDecimal salePrice,
        @Schema(description = "Se o produto aceita movimentações", example = "true") boolean active,
        @Schema(description = "Versão do registro, enviada nas edições", example = "0") long version) {

    static ProductResponse from(Product product) {
        return new ProductResponse(product.getId(), product.getSku(), product.getName(), product.getUnit(),
                product.getMinQuantity(), product.getDescription(), product.getCategoryId(),
                withoutTrailingZeros(product.getCostPrice()), withoutTrailingZeros(product.getSalePrice()),
                product.isActive(), product.getVersion());
    }

    // a coluna devolve 10.0000, e o cliente deve ver 10
    static BigDecimal withoutTrailingZeros(BigDecimal price) {
        if (price == null) {
            return null;
        }
        var stripped = price.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
