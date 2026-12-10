package com.multivendor.marketplace.vendor.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Vendor life cycle. Every change goes through {@link #canMoveTo} so the rules live in one place.
 *
 * <pre>
 * PENDING_REVIEW -> ACTIVE | NEEDS_INFO | REJECTED
 * NEEDS_INFO     -> PENDING_REVIEW (resubmitted) | REJECTED
 * ACTIVE         -> SUSPENDED | TERMINATED
 * SUSPENDED      -> ACTIVE (reinstated) | TERMINATED
 * REJECTED, TERMINATED: final
 * </pre>
 */
public enum VendorStatus {
    PENDING_REVIEW,
    NEEDS_INFO,
    REJECTED,
    /** Approved: products visible, new orders accepted, payouts made. */
    ACTIVE,
    /** Temporarily blocked: products hidden, no new orders, payouts held. */
    SUSPENDED,
    /** Relationship ended: final settlement only. */
    TERMINATED;

    private static final Map<VendorStatus, Set<VendorStatus>> ALLOWED = Map.of(
            PENDING_REVIEW, EnumSet.of(ACTIVE, NEEDS_INFO, REJECTED),
            NEEDS_INFO, EnumSet.of(PENDING_REVIEW, REJECTED),
            REJECTED, EnumSet.noneOf(VendorStatus.class),
            ACTIVE, EnumSet.of(SUSPENDED, TERMINATED),
            SUSPENDED, EnumSet.of(ACTIVE, TERMINATED),
            TERMINATED, EnumSet.noneOf(VendorStatus.class));

    public boolean canMoveTo(VendorStatus target) {
        return ALLOWED.get(this).contains(target);
    }

    /** Whether the vendor still exists as a business relationship (not rejected or terminated). */
    public boolean isLive() {
        return this != REJECTED && this != TERMINATED;
    }
}
