package com.stockflow.catalog.internal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

// sku e unidade não fazem parte do contrato de edição, o que vier deles no corpo é ignorado
record UpdateProductRequest(
        @NotBlank @Size(max = 150) String name,
        @Size(max = 1000) String description,
        Long categoryId,
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal costPrice,
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal salePrice,
        @PositiveOrZero @Digits(integer = 11, fraction = 3) BigDecimal minQuantity,
        @NotNull Long version) {

    // espaços nas pontas são ignorados, então precisam sair antes da validação
    UpdateProductRequest {
        name = name == null ? null : name.trim();
        description = ProductText.optional(description);
    }
}
