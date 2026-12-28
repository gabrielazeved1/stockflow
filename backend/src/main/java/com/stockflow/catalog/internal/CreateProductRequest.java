package com.stockflow.catalog.internal;

import com.stockflow.catalog.UnitOfMeasure;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

record CreateProductRequest(
        @NotBlank
        @Size(max = 64)
        @Pattern(regexp = "\\s*[A-Za-z0-9][A-Za-z0-9._-]*\\s*",
                message = "deve começar com letra ou número e conter apenas letras, números, ponto, hífen ou sublinhado")
        @Schema(description = "Código único do produto, guardado em maiúsculas", example = "CAF-001") String sku,
        @Schema(description = "Nome do produto", example = "Café torrado 500 g")
        @NotBlank @Size(max = 150) String name,
        @Schema(description = "Unidade de medida. UN, CX e PCT só aceitam quantidades inteiras", example = "PCT")
        @NotNull UnitOfMeasure unit,
        @Schema(description = "Quantidade mínima em estoque, abaixo dela o produto entra no estoque baixo", example = "10")
        @PositiveOrZero @Digits(integer = 11, fraction = 3) BigDecimal minQuantity,
        @Schema(description = "Descrição livre", example = "Café torrado e moído, pacote de 500 g")
        @Size(max = 1000) String description,
        @Schema(description = "Categoria do produto", example = "3") Long categoryId,
        @Schema(description = "Preço de custo, base do valor estimado do estoque", example = "12.5")
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal costPrice,
        @Schema(description = "Preço de venda", example = "18.9")
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal salePrice) {

    CreateProductRequest {
        description = ProductText.optional(description);
    }
}
