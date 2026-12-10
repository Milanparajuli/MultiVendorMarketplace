package com.multivendor.marketplace.payment.provider;

import java.math.BigDecimal;

/**
 * What a provider's status API says about one payment, reduced to what we act on.
 *
 * @param amount        what the provider says was paid (null unless PAID or REFUNDED)
 * @param transactionId the provider's own transaction id (null unless PAID or REFUNDED)
 * @param rawStatus     the provider's status text, kept for investigation
 */
public record ProviderCheck(Outcome outcome, BigDecimal amount, String transactionId, String rawStatus) {

    public enum Outcome {
        /** Money received. */
        PAID,
        /** Money was received and the provider has since refunded some or all of it. */
        REFUNDED,
        /** Started but not finished at the provider; may still complete. */
        PENDING,
        /** The provider itself does not know yet (eSewa AMBIGUOUS). Never treated as failed. */
        AMBIGUOUS,
        /** The provider has no payment for this reference (not started, or abandoned before paying). */
        NOT_FOUND,
        /** The provider closed it unpaid because time ran out. */
        EXPIRED,
        /** The customer cancelled at the provider. */
        CANCELLED
    }

    public static ProviderCheck of(Outcome outcome, String rawStatus) {
        return new ProviderCheck(outcome, null, null, rawStatus);
    }

    public boolean received() {
        return outcome == Outcome.PAID || outcome == Outcome.REFUNDED;
    }
}
