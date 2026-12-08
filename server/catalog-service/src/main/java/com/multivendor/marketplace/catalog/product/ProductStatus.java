package com.multivendor.marketplace.catalog.product;

import java.util.EnumSet;
import java.util.Set;

/**
 * Product lifecycle (guide 4.3). "Out of stock" is not a status: it is shown from inventory, so a product
 * returns to sale by itself when stock arrives.
 */
public enum ProductStatus {
    DRAFT,
    PENDING_APPROVAL,
    ACTIVE,
    REJECTED,
    /** Taken off sale by the vendor; can be shown again without review. */
    HIDDEN,
    /** Taken down by the marketplace for breaking the rules; final. */
    REMOVED;

    public Set<ProductStatus> next() {
        return switch (this) {
            case DRAFT, REJECTED -> EnumSet.of(PENDING_APPROVAL);
            case PENDING_APPROVAL -> EnumSet.of(ACTIVE, REJECTED, REMOVED);
            case ACTIVE -> EnumSet.of(HIDDEN, PENDING_APPROVAL, REMOVED);
            case HIDDEN -> EnumSet.of(ACTIVE, PENDING_APPROVAL, REMOVED);
            case REMOVED -> EnumSet.noneOf(ProductStatus.class);
        };
    }

    public boolean canTransitionTo(ProductStatus target) {
        return next().contains(target);
    }

    /** Approved content: editing it must send the product back for review (guide 4.5). */
    public boolean isApproved() {
        return this == ACTIVE || this == HIDDEN;
    }
}
