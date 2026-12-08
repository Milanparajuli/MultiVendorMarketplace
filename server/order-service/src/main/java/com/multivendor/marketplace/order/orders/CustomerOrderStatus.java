package com.multivendor.marketplace.order.orders;

import java.util.Collection;
import java.util.List;

/** The single status a customer sees, built from the vendor order statuses (guide 7.3). */
public enum CustomerOrderStatus {
    PLACED, CONFIRMED, PARTIALLY_DISPATCHED, DISPATCHED, PARTIALLY_DELIVERED, DELIVERED, PARTIALLY_CANCELLED, CANCELLED;

    /**
     * <ul>
     *   <li>nothing active: CANCELLED</li>
     *   <li>every active part delivered: DELIVERED (even if another part was cancelled)</li>
     *   <li>some parts cancelled, the rest not all delivered: PARTIALLY_CANCELLED</li>
     *   <li>otherwise, from the active parts: some delivered: PARTIALLY_DELIVERED; all dispatched: DISPATCHED;
     *       some dispatched: PARTIALLY_DISPATCHED; all accepted: CONFIRMED; else PLACED</li>
     * </ul>
     * A failed delivery attempt counts as dispatched: the goods are with the courier.
     */
    public static CustomerOrderStatus of(Collection<VendorOrderStatus> parts) {
        List<VendorOrderStatus> active = parts.stream().filter(VendorOrderStatus::active).toList();
        if (active.isEmpty()) {
            return CANCELLED;
        }
        long delivered = active.stream().filter(s -> s == VendorOrderStatus.DELIVERED).count();
        if (delivered == active.size()) {
            return DELIVERED;
        }
        if (active.size() < parts.size()) {
            return PARTIALLY_CANCELLED;
        }
        if (delivered > 0) {
            return PARTIALLY_DELIVERED;
        }
        long shipped = active.stream().filter(s -> s == VendorOrderStatus.DISPATCHED || s == VendorOrderStatus.DELIVERY_FAILED).count();
        if (shipped == active.size()) {
            return DISPATCHED;
        }
        if (shipped > 0) {
            return PARTIALLY_DISPATCHED;
        }
        return active.stream().allMatch(s -> s == VendorOrderStatus.ACCEPTED) ? CONFIRMED : PLACED;
    }
}
