package com.multivendor.marketplace.payment.provider;

import com.multivendor.marketplace.shared.kernel.tenant.Feature;

/** The online wallets a marketplace can offer, each behind its own plan feature. */
public enum PaymentProvider {
    ESEWA(Feature.PAYMENT_ESEWA, "eSewa"),
    KHALTI(Feature.PAYMENT_KHALTI, "Khalti");

    private final Feature feature;
    private final String displayName;

    PaymentProvider(Feature feature, String displayName) {
        this.feature = feature;
        this.displayName = displayName;
    }

    public Feature feature() {
        return feature;
    }

    public String displayName() {
        return displayName;
    }
}
