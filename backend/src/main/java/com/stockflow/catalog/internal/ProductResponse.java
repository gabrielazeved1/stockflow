package com.stockflow.catalog.internal;

import com.stockflow.catalog.UnitOfMeasure;
import java.math.BigDecimal;

record ProductResponse(Long id, String sku, String name, UnitOfMeasure unit, BigDecimal minQuantity,
        String description, Long categoryId, BigDecimal costPrice, BigDecimal salePrice, boolean active,
        long version) {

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
