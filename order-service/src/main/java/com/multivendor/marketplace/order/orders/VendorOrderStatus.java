package com.multivendor.marketplace.order.orders;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** One vendor's part of a customer order (guide 7). Each moves on its own. */
public enum VendorOrderStatus {
    AWAITING_ACCEPTANCE,
    ACCEPTED,
    DISPATCHED,
    /** A delivery attempt failed; the courier will try again, or the goods go back to the vendor. */
    DELIVERY_FAILED,
    DELIVERED,
    REJECTED,
    CANCELLED;

    private static final Map<VendorOrderStatus, Set<VendorOrderStatus>> ALLOWED = Map.of(
            AWAITING_ACCEPTANCE, EnumSet.of(ACCEPTED, REJECTED, CANCELLED),
            ACCEPTED, EnumSet.of(DISPATCHED, CANCELLED),
            DISPATCHED, EnumSet.of(DELIVERED, DELIVERY_FAILED),
            DELIVERY_FAILED, EnumSet.of(DISPATCHED, CANCELLED),
            DELIVERED, EnumSet.noneOf(VendorOrderStatus.class),
            REJECTED, EnumSet.noneOf(VendorOrderStatus.class),
            CANCELLED, EnumSet.noneOf(VendorOrderStatus.class));

    public boolean canMoveTo(VendorOrderStatus target) {
        return ALLOWED.get(this).contains(target);
    }

    /** Still part of the sale (not rejected or cancelled). */
    public boolean active() {
        return this != REJECTED && this != CANCELLED;
    }

    /** The customer may still cancel: nothing has left the vendor yet (guide 7.4). */
    public boolean beforeDispatch() {
        return this == AWAITING_ACCEPTANCE || this == ACCEPTED;
    }
}
