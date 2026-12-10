package com.multivendor.marketplace.payment.attempt;

/**
 * <ul>
 *   <li>INITIATED: created; the customer was sent to the provider.</li>
 *   <li>PENDING: the provider reports it unfinished or unclear; still open.</li>
 *   <li>PAID: the provider's status API confirmed it; final, credited once.</li>
 *   <li>FAILED: it could not be started (no payment page was ever shown).</li>
 *   <li>EXPIRED, CANCELLED: closed unpaid at the provider.</li>
 *   <li>SUPERSEDED: the customer started another payment for the order.</li>
 * </ul>
 * Only INITIATED and PENDING are open (one per order). A closed attempt that the provider later reports paid
 * still becomes PAID: the money is real, and the order then shows what is to be refunded.
 */
public enum AttemptStatus {
    INITIATED, PENDING, PAID, FAILED, EXPIRED, CANCELLED, SUPERSEDED;

    public boolean open() {
        return this == INITIATED || this == PENDING;
    }
}
