package com.multivendor.marketplace.order.orders;

/** How the customer will pay (guide 2.2). All are recorded and verified by staff; none is processed online. */
public enum PaymentMethod {
    ESEWA, KHALTI, BANK_TRANSFER, QR, CASH_ON_DELIVERY;

    public boolean prepaid() {
        return this != CASH_ON_DELIVERY;
    }
}
