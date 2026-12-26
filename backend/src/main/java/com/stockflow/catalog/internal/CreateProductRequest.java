package com.stockflow.catalog.internal;

import com.stockflow.catalog.UnitOfMeasure;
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
        String sku,
        @NotBlank @Size(max = 150) String name,
        @NotNull UnitOfMeasure unit,
        @PositiveOrZero @Digits(integer = 11, fraction = 3) BigDecimal minQuantity,
        @Size(max = 1000) String description,
        Long categoryId,
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal costPrice,
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal salePrice) {

    CreateProductRequest {
        description = ProductText.optional(description);
    }
}
