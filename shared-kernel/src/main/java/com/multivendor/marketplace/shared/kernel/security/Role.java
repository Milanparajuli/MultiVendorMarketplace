package com.multivendor.marketplace.shared.kernel.security;

/** Platform roles carried in user access tokens. Vendor-level permissions are checked by the vendor service, not here. */
public enum Role {
    /** Buys products. Every self-registered user. */
    CUSTOMER,
    /** Owns at least one approved vendor. */
    VENDOR_OWNER,
    /** Works for a vendor with limited permissions. */
    VENDOR_STAFF,
    /** Marketplace staff: vendor and product moderation, order follow-up, returns. */
    MODERATOR,
    /** Marketplace staff: payment verification, refunds, settlements, accounting. */
    FINANCE,
    /** Marketplace owner/administrator. */
    ADMIN,
    /** Platform owner: creates marketplaces and sets their plans. Exists only at the platform level, never in a marketplace. */
    SUPER_ADMIN;

    public String authority() {
        return "ROLE_" + name();
    }
}
