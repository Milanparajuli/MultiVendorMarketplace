package com.multivendor.marketplace.shared.kernel.tenant;

/**
 * What a marketplace's plan can switch on or off. The super-admin chooses them per plan and per tenant; code
 * only declares which feature an endpoint needs. A feature with a {@link #requires() parent} is only effective
 * while its parent is on (e.g. eSewa needs payments).
 */
public enum Feature {

    PAYMENTS(null, "Collect, verify and refund payments (payment-service). Off: cash on delivery only."),
    PAYMENT_ESEWA(PAYMENTS, "Customers can pay with eSewa."),
    PAYMENT_KHALTI(PAYMENTS, "Customers can pay with Khalti."),
    PAYMENT_FONEPAY(PAYMENTS, "Customers can pay by Fonepay QR."),
    PAYMENT_BANK_TRANSFER(PAYMENTS, "Customers can pay by bank transfer."),
    CASH_ON_DELIVERY(null, "Customers can pay the courier on delivery."),
    COUPONS(null, "Marketplace coupons at checkout."),
    MULTI_VENDOR(null, "Other businesses can apply to sell. Off: only stores created by the marketplace."),
    VENDOR_STAFF(null, "Stores can add team members with limited permissions."),
    DEVICE_MANAGEMENT(null, "Users can see their devices and sign them out."),
    CUSTOM_DOMAIN(null, "The marketplace can use its own domain name.");

    private final Feature requires;
    private final String description;

    Feature(Feature requires, String description) {
        this.requires = requires;
        this.description = description;
    }

    public Feature requires() {
        return requires;
    }

    public String description() {
        return description;
    }
}
