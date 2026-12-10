package com.multivendor.marketplace.order.coupon;

public enum DiscountType {
    /** Whole rupees off the goods subtotal. */
    FIXED,
    /** A share of the goods subtotal, in basis points (1000 = 10%), rounded down to whole rupees. */
    PERCENT
}
