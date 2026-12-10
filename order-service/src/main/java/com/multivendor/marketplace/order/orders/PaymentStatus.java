package com.multivendor.marketplace.order.orders;

import java.math.BigDecimal;

/** Payment status, separate from delivery status (guide 9.5). Only verified payments count. */
public enum PaymentStatus {
    UNPAID, PARTIALLY_PAID, PAID, OVERPAID, PARTIALLY_REFUNDED, REFUNDED;

    /**
     * From what the customer owes now and what payment-service has verified and refunded:
     * more kept than owed is OVERPAID (a refund is due); after refunds, REFUNDED when nothing is kept, otherwise
     * PARTIALLY_REFUNDED; then PAID, PARTIALLY_PAID or UNPAID.
     */
    public static PaymentStatus of(BigDecimal payable, BigDecimal verified, BigDecimal refunded) {
        BigDecimal kept = verified.subtract(refunded);
        if (verified.signum() == 0) {
            return UNPAID;
        }
        if (kept.compareTo(payable) > 0) {
            return OVERPAID;
        }
        if (refunded.signum() > 0) {
            return kept.signum() <= 0 ? REFUNDED : PARTIALLY_REFUNDED;
        }
        return kept.compareTo(payable) == 0 ? PAID : PARTIALLY_PAID;
    }

    /** Enough has been verified to dispatch a prepaid order. */
    public boolean coversPayable() {
        return this == PAID || this == OVERPAID;
    }
}
