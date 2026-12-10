package com.multivendor.marketplace.vendor.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "vendor_status_history")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VendorStatusChange extends AppendOnlyRecord {

    @Column(name = "vendor_id", nullable = false, updatable = false)
    private UUID vendorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false, length = 20)
    private VendorStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false, length = 20)
    private VendorStatus toStatus;

    @Column(name = "reason", updatable = false, length = 1000)
    private String reason;

    @Column(name = "actor", nullable = false, updatable = false, length = 100)
    private String actor;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    public VendorStatusChange(UUID vendorId, VendorStatus fromStatus, VendorStatus toStatus, String reason, String actor,
                              Instant occurredAt) {
        this.vendorId = vendorId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.reason = reason;
        this.actor = actor;
        this.occurredAt = occurredAt;
    }
}
