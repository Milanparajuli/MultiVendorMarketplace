package com.multivendor.marketplace.vendor.member;

import java.util.EnumSet;
import java.util.Set;

/** What a vendor team member may do for that vendor. The owner holds all of them. */
public enum VendorPermission {
    MANAGE_PRODUCTS,
    MANAGE_INVENTORY,
    MANAGE_ORDERS,
    VIEW_FINANCE,
    /** Owner only: store profile and application details. */
    MANAGE_STORE,
    /** Owner only: bank or wallet details. */
    MANAGE_PAYOUTS,
    /** Owner only: adding and removing staff. */
    MANAGE_STAFF;

    public static final Set<VendorPermission> OWNER_ONLY = EnumSet.of(MANAGE_STORE, MANAGE_PAYOUTS, MANAGE_STAFF);

    public static Set<VendorPermission> all() {
        return EnumSet.allOf(VendorPermission.class);
    }
}
