package com.multivendor.marketplace.order.orders;

/** How the customer will pay (guide 2.2). All are recorded and verified by staff; none is processed online. */
public enum PaymentMethod {
    ESEWA, KHALTI, BANK_TRANSFER, QR, CASH_ON_DELIVERY;

    public boolean prepaid() {
        return this != CASH_ON_DELIVERY;
    }

    /** The plan feature that offers this method; QR payments are Fonepay QR. */
    public com.multivendor.marketplace.shared.kernel.tenant.Feature feature() {
        return switch (this) {
            case ESEWA -> com.multivendor.marketplace.shared.kernel.tenant.Feature.PAYMENT_ESEWA;
            case KHALTI -> com.multivendor.marketplace.shared.kernel.tenant.Feature.PAYMENT_KHALTI;
            case BANK_TRANSFER -> com.multivendor.marketplace.shared.kernel.tenant.Feature.PAYMENT_BANK_TRANSFER;
            case QR -> com.multivendor.marketplace.shared.kernel.tenant.Feature.PAYMENT_FONEPAY;
            case CASH_ON_DELIVERY -> com.multivendor.marketplace.shared.kernel.tenant.Feature.CASH_ON_DELIVERY;
        };
    }
}
