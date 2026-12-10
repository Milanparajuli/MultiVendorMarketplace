package com.multivendor.marketplace.vendor.payout;

public enum PayoutAccountStatus {
    /** Submitted by the vendor, waiting for finance to check it against the bank or wallet. */
    PENDING_VERIFICATION,
    /** The account payouts go to. At most one per vendor. */
    VERIFIED,
    REJECTED,
    /** Replaced by a newer account. */
    SUPERSEDED
}
