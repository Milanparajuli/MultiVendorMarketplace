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
    CUSTOM_DOMAIN(null, "The marketplace can use its own domain name."),
    REVIEWS(null, "Customers rate and review products delivered to them; stores reply."),
    PRODUCT_QUESTIONS(null, "Shoppers ask questions on product pages; stores answer in public."),
    SPONSORED_PRODUCTS(null, "Stores pay to show products in sponsored places."),
    PRODUCT_IMPORT(null, "Stores add many products at once from a CSV file."),
    RECOMMENDATIONS(null, "Bought together, similar, trending and personal picks."),
    BACK_IN_STOCK_ALERTS(null, "Customers ask to be told when a sold-out option is back."),
    CART_REMINDERS(null, "Customers are reminded of a cart they left.");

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
