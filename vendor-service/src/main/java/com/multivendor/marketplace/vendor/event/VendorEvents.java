package com.multivendor.marketplace.vendor.event;

import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import com.multivendor.marketplace.vendor.domain.Vendor;
import com.multivendor.marketplace.vendor.domain.VendorStatus;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Events other services rely on. {@code vendor.updated} carries a full snapshot, so a receiver only has to keep
 * the newest one it has seen (compare {@code occurredAt}); a lost or reordered event can never leave it half-updated.
 */
@Component
public class VendorEvents {

    public static final String VENDOR_UPDATED = "vendor.updated";
    /**
     * For communication-service: tell the store's owner what happened to it (approved, needs information, ...), and the
     * marketplace's reviewers when an application arrives ({@code to} PENDING_REVIEW; {@code from} null when new).
     */
    public static final String STATUS_CHANGED = "vendor.status-changed";

    private final OutboxPublisher outbox;

    public VendorEvents(OutboxPublisher outbox) {
        this.outbox = outbox;
    }

    /** Call inside the transaction that changed the vendor's status or store profile. */
    public void updated(Vendor vendor) {
        outbox.publish(VENDOR_UPDATED, vendor.getId(), new VendorSnapshot(vendor.getId(), vendor.getStatus(),
                vendor.getSlug(), vendor.getDisplayName()));
    }

    /** Call inside the transaction that changed the status; {@code reason} is what the staff member wrote (may be null). */
    public void statusChanged(Vendor vendor, VendorStatus from, String reason) {
        outbox.publish(STATUS_CHANGED, vendor.getId(), new StatusChanged(vendor.getId(), vendor.getOwnerUserId(),
                vendor.getDisplayName(), from, vendor.getStatus(), reason));
    }

    public record StatusChanged(UUID vendorId, UUID ownerUserId, String displayName, VendorStatus from, VendorStatus to,
                                String reason) {
    }

    public record VendorSnapshot(UUID vendorId, VendorStatus status, String slug, String displayName) {
    }
}
