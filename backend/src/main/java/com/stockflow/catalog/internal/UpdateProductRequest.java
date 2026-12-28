package com.stockflow.catalog.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

// sku e unidade não fazem parte do contrato de edição, o que vier deles no corpo é ignorado
record UpdateProductRequest(
        @Schema(description = "Nome do produto", example = "Café torrado 500 g")
        @NotBlank @Size(max = 150) String name,
        @Schema(description = "Descrição livre", example = "Café torrado e moído, pacote de 500 g")
        @Size(max = 1000) String description,
        @Schema(description = "Categoria do produto", example = "3") Long categoryId,
        @Schema(description = "Preço de custo, base do valor estimado do estoque", example = "12.5")
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal costPrice,
        @Schema(description = "Preço de venda", example = "18.9")
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal salePrice,
        @Schema(description = "Quantidade mínima em estoque", example = "10")
        @PositiveOrZero @Digits(integer = 11, fraction = 3) BigDecimal minQuantity,
        @Schema(description = "Versão lida do produto, para detectar edição concorrente", example = "0")
        @NotNull Long version) {

    // espaços nas pontas são ignorados, então precisam sair antes da validação
    UpdateProductRequest {
        name = name == null ? null : name.trim();
        description = ProductText.optional(description);
    }
}
