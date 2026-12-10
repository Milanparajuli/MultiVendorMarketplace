package com.multivendor.marketplace.shared.kernel.tenant;

/** Countable limits of a plan. A missing limit means unlimited. */
public enum Quota {

    MAX_VENDORS(false, "Stores in the marketplace (approved or applying)."),
    MAX_PRODUCTS(false, "Products created, all stores together; deleting a draft gives its place back."),
    ORDERS_PER_MONTH(true, "Orders placed per calendar month (UTC).");

    private final boolean monthly;
    private final String description;

    Quota(boolean monthly, String description) {
        this.monthly = monthly;
        this.description = description;
    }

    public boolean monthly() {
        return monthly;
    }

    public String description() {
        return description;
    }
}
