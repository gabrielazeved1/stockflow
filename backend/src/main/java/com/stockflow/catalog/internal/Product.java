package com.stockflow.catalog.internal;

import com.stockflow.catalog.UnitOfMeasure;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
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

    private String description;

    @Column(name = "category_id")
    private Long categoryId;

    @Column(name = "cost_price")
    private BigDecimal costPrice;

    @Column(name = "sale_price")
    private BigDecimal salePrice;

    private boolean active;

    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Version
    private long version;

    protected Product() {
    }

    public Product(String sku, String name, UnitOfMeasure unit, BigDecimal minQuantity, String description,
            Long categoryId, BigDecimal costPrice, BigDecimal salePrice) {
        this.sku = sku.trim().toUpperCase(Locale.ROOT);
        this.name = name.trim();
        this.unit = unit;
        this.minQuantity = minQuantity;
        this.description = description;
        this.categoryId = categoryId;
        this.costPrice = costPrice;
        this.salePrice = salePrice;
        this.active = true;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    @PreUpdate
    void touch() {
        this.updatedAt = Instant.now();
    }

    // sku e unidade ficam de fora de propósito: o saldo e as movimentações dependem deles
    void edit(String name, String description, Long categoryId, BigDecimal costPrice, BigDecimal salePrice,
            BigDecimal minQuantity) {
        this.name = name.trim();
        this.description = description;
        this.categoryId = categoryId;
        this.costPrice = costPrice;
        this.salePrice = salePrice;
        this.minQuantity = minQuantity;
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

    public String getDescription() {
        return description;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public BigDecimal getCostPrice() {
        return costPrice;
    }

    public BigDecimal getSalePrice() {
        return salePrice;
    }

    public long getVersion() {
        return version;
    }

    public boolean isActive() {
        return active;
    }
}
