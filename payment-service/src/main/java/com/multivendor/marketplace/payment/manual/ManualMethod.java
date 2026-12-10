package com.multivendor.marketplace.payment.manual;

import com.multivendor.marketplace.shared.kernel.tenant.Feature;

/** Ways to pay without a provider's API. Each matches the payment method of the same name chosen at checkout. */
public enum ManualMethod {
    BANK_TRANSFER(Feature.PAYMENT_BANK_TRANSFER, true),
    /** Scanning the marketplace's QR (Fonepay or bank QR) in a banking or wallet app. */
    QR(Feature.PAYMENT_FONEPAY, true),
    /** Cash the courier collected; recorded by staff, never by the customer. */
    CASH_ON_DELIVERY(Feature.CASH_ON_DELIVERY, false);

    private final Feature feature;
    private final boolean customerReported;

    ManualMethod(Feature feature, boolean customerReported) {
        this.feature = feature;
        this.customerReported = customerReported;
    }

    public Feature feature() {
        return feature;
    }

    /** True when the customer reports it (and the order waits while it is verified). */
    public boolean customerReported() {
        return customerReported;
    }
}
