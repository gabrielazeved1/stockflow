package com.stockflow.catalog.internal;

import com.stockflow.catalog.UnitOfMeasure;
import java.math.BigDecimal;

record ProductResponse(Long id, String sku, String name, UnitOfMeasure unit, BigDecimal minQuantity, boolean active) {

    static ProductResponse from(Product product) {
        return new ProductResponse(product.getId(), product.getSku(), product.getName(), product.getUnit(),
                product.getMinQuantity(), product.isActive());
    }
}
