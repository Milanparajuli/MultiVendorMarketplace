package com.multivendor.marketplace.catalog.commission;

import com.multivendor.marketplace.shared.persistence.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/**
 * A commission rate for one store ({@code vendorId}), one category ({@code categoryId}), a store in one category
 * (both), or the whole marketplace (neither), in force from {@code startsAt} until {@code endsAt} (open-ended when
 * null). Only the end can change, and only to end it early.
 */
@Entity
// Deleting sets deleted_at; every JPA read skips deleted rows.
@org.hibernate.annotations.SoftDelete(strategy = org.hibernate.annotations.SoftDeleteType.TIMESTAMP, columnName = "deleted_at")
@Table(name = "commission_rules")
public class CommissionRule implements Persistable<UUID> {

    @Id
    private UUID id = UuidV7.generate();

    @Column(name = "vendor_id", updatable = false)
    private UUID vendorId;

    @Column(name = "category_id", updatable = false)
    private UUID categoryId;

    @Column(name = "rate_bps", nullable = false, updatable = false)
    private int rateBps;

    @Column(name = "starts_at", nullable = false, updatable = false)
    private Instant startsAt;

    @Column(name = "ends_at")
    private Instant endsAt;

    @Column(length = 300, updatable = false)
    private String note;

    @Column(name = "created_by", nullable = false, length = 64, updatable = false)
    private String createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "ended_by", length = 64)
    private String endedBy;

    @Transient
    private boolean isNew = true;

    protected CommissionRule() {
    }

    public CommissionRule(UUID vendorId, UUID categoryId, int rateBps, Instant startsAt, Instant endsAt, String note,
                          String createdBy, Instant createdAt) {
        this.vendorId = vendorId;
        this.categoryId = categoryId;
        this.rateBps = rateBps;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.note = note;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    @PostLoad
    @PostPersist
    void loaded() {
        isNew = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public boolean hasStarted(Instant now) {
        return !startsAt.isAfter(now);
    }

    public boolean hasEnded(Instant now) {
        return endsAt != null && !endsAt.isAfter(now);
    }

    public void endAt(Instant now, String by) {
        endsAt = now;
        endedBy = by;
    }

    public UUID getVendorId() {
        return vendorId;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public int getRateBps() {
        return rateBps;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public Instant getEndsAt() {
        return endsAt;
    }
}
