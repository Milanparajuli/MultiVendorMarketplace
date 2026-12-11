package com.multivendor.marketplace.catalog.product;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One sellable variation with its own SKU and price (guide 4.2). Stock lives in inventory-service; the
 * {@code inStock} flag is a read-only copy kept up to date by inventory events, never written by this entity.
 */
@Entity
// Deleted drafts are kept with deleted_at set (ProductService.deleteDraft); JPA reads skip them.
@org.hibernate.annotations.SQLRestriction("deleted_at is null")
@Table(name = "product_variants")
public class ProductVariant extends BaseEntity {

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "vendor_id", nullable = false, updatable = false)
    private UUID vendorId;

    @Column(nullable = false, length = 64, updatable = false)
    private String sku;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "in_stock", insertable = false, updatable = false)
    private boolean inStock;

    @Column(name = "stock_as_of", insertable = false, updatable = false)
    private Instant stockAsOf;

    protected ProductVariant() {
    }

    public ProductVariant(UUID productId, UUID vendorId, String sku, String name, BigDecimal price) {
        this.productId = productId;
        this.vendorId = vendorId;
        this.sku = sku;
        this.name = name;
        this.price = price;
    }

    /** Price changes apply to future orders only; placed orders keep the price they were sold at (guide 4.4). */
    public void update(String name, BigDecimal price, boolean active) {
        this.name = name;
        this.price = price;
        this.active = active;
    }

    public UUID getProductId() {
        return productId;
    }

    public UUID getVendorId() {
        return vendorId;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isInStock() {
        return inStock;
    }
}
