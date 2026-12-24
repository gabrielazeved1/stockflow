package com.stockflow.catalog;

public record ProductSnapshot(long id, String sku, UnitOfMeasure unit, boolean active) {
}
