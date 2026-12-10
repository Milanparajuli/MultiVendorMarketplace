package com.multivendor.marketplace.catalog.product;

import com.multivendor.marketplace.shared.persistence.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/** One step of a product's history. Never changed once written (enforced by a database trigger). */
@Entity
@Table(name = "product_status_history")
public class ProductStatusChange implements Persistable<UUID> {

    @Id
    private UUID id = UuidV7.generate();

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 20, updatable = false)
    private ProductStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20, updatable = false)
    private ProductStatus toStatus;

    @Column(length = 500, updatable = false)
    private String reason;

    @Column(nullable = false, length = 100, updatable = false)
    private String actor;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ProductStatusChange() {
    }

    public ProductStatusChange(UUID productId, ProductStatus fromStatus, ProductStatus toStatus, String reason,
                               String actor, Instant createdAt) {
        this.productId = productId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.reason = reason;
        this.actor = actor;
        this.createdAt = createdAt;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return true;
    }

    public ProductStatus getFromStatus() {
        return fromStatus;
    }

    public ProductStatus getToStatus() {
        return toStatus;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
