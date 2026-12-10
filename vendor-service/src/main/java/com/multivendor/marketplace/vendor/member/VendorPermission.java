package com.multivendor.marketplace.vendor.member;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * What a store team member may do for that store, like the permissions of a role system: given directly or through
 * the store's roles. The owner holds all of them. A permission that changes something brings the matching view with
 * it (MANAGE_ORDERS lets you see orders), so a grant never has to list both.
 *
 * <p>Other services check these names as strings; vendor-service always answers with the effective set.
 */
public enum VendorPermission {
    VIEW_PRODUCTS,
    /** Create, edit, submit, hide and delete products. */
    MANAGE_PRODUCTS,
    VIEW_REVIEWS,
    REPLY_REVIEWS,
    /** Stock levels, history and warehouses. */
    VIEW_INVENTORY,
    /** Restock, correct and write off stock; low-stock alerts; instant moves between warehouses. */
    MANAGE_INVENTORY,
    /** Add, edit, close and reopen warehouses. */
    MANAGE_WAREHOUSES,
    VIEW_TRANSFERS,
    /** Draft, edit, send and cancel transfers between warehouses. */
    MANAGE_TRANSFERS,
    /** Record what arrived on a transfer. */
    RECEIVE_TRANSFERS,
    VIEW_ORDERS,
    /** Accept, reject and dispatch orders. */
    MANAGE_ORDERS,
    /** Approve, refuse and receive returns. */
    MANAGE_RETURNS,
    /** Commission rates and earnings. */
    VIEW_FINANCE,
    /** Invite and remove team members, manage roles; only with permissions the person holds. */
    MANAGE_STAFF,
    /** Owner only: store profile and application details. */
    MANAGE_STORE,
    /** Owner only: bank or wallet details. */
    MANAGE_PAYOUTS;

    public static final Set<VendorPermission> OWNER_ONLY = Collections.unmodifiableSet(EnumSet.of(MANAGE_STORE, MANAGE_PAYOUTS));

    private static final Map<VendorPermission, Set<VendorPermission>> IMPLIES = Map.of(
            MANAGE_PRODUCTS, EnumSet.of(VIEW_PRODUCTS),
            REPLY_REVIEWS, EnumSet.of(VIEW_REVIEWS),
            MANAGE_INVENTORY, EnumSet.of(VIEW_INVENTORY),
            MANAGE_WAREHOUSES, EnumSet.of(VIEW_INVENTORY),
            // Choosing what to send needs the stock and the warehouses.
            MANAGE_TRANSFERS, EnumSet.of(VIEW_TRANSFERS, VIEW_INVENTORY),
            RECEIVE_TRANSFERS, EnumSet.of(VIEW_TRANSFERS),
            MANAGE_ORDERS, EnumSet.of(VIEW_ORDERS),
            MANAGE_RETURNS, EnumSet.of(VIEW_ORDERS));

    public static Set<VendorPermission> all() {
        return EnumSet.allOf(VendorPermission.class);
    }

    /** The permissions plus everything they bring with them. */
    public static Set<VendorPermission> withImplied(Collection<VendorPermission> permissions) {
        Set<VendorPermission> out = EnumSet.noneOf(VendorPermission.class);
        for (VendorPermission p : permissions) {
            out.add(p);
            out.addAll(IMPLIES.getOrDefault(p, Set.of()));
        }
        return out;
    }
}
