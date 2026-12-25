package com.stockflow.catalog.internal;

import com.stockflow.catalog.UnitOfMeasure;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.util.Locale;

@Entity
@Table(name = "products")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String sku;

    private String name;

    @Enumerated(EnumType.STRING)
    private UnitOfMeasure unit;

    @Column(name = "min_quantity")
    private BigDecimal minQuantity;

    private boolean active;

    @Version
    private long version;

    protected Product() {
    }

    public Product(String sku, String name, UnitOfMeasure unit, BigDecimal minQuantity) {
        this.sku = sku.trim().toUpperCase(Locale.ROOT);
        this.name = name.trim();
        this.unit = unit;
        this.minQuantity = minQuantity;
        this.active = true;
    }

    void activate() {
        this.active = true;
    }

    void deactivate() {
        this.active = false;
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public UnitOfMeasure getUnit() {
        return unit;
    }

    public BigDecimal getMinQuantity() {
        return minQuantity;
    }

    public boolean isActive() {
        return active;
    }
}
