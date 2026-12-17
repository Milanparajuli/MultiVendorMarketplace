package com.multivendor.marketplace.shared.kernel.tenant;

/**
 * What a marketplace's plan can switch on or off. The super-admin chooses them per plan and per tenant; code
 * only declares which feature an endpoint needs. A feature with a {@link #requires() parent} is only effective
 * while its parent is on (e.g. eSewa needs payments).
 */
public enum Feature {

    PAYMENTS(null, "Online payments", "Collect, verify and refund payments (payment-service). Off: cash on delivery only."),
    PAYMENT_ESEWA(PAYMENTS, "eSewa payments", "Customers can pay with eSewa."),
    PAYMENT_KHALTI(PAYMENTS, "Khalti payments", "Customers can pay with Khalti."),
    PAYMENT_FONEPAY(PAYMENTS, "Fonepay QR payments", "Customers can pay by Fonepay QR."),
    PAYMENT_BANK_TRANSFER(PAYMENTS, "Bank transfer payments", "Customers can pay by bank transfer."),
    CASH_ON_DELIVERY(null, "Cash on delivery", "Customers can pay the courier on delivery."),
    COUPONS(null, "Coupons and festival discounts", "Marketplace coupons at checkout."),
    MULTI_VENDOR(null, "Selling by other businesses", "Other businesses can apply to sell. Off: only stores created by the marketplace."),
    VENDOR_STAFF(null, "Store staff accounts", "Stores can add team members with limited permissions."),
    DEVICE_MANAGEMENT(null, "Device management and sign-in history", "Users can see their devices and sign them out."),
    CUSTOM_DOMAIN(null, "Custom domain", "The marketplace can use its own domain name."),
    REVIEWS(null, "Product reviews", "Customers rate and review products delivered to them; stores reply."),
    PRODUCT_QUESTIONS(null, "Product questions", "Shoppers ask questions on product pages; stores answer in public."),
    SPONSORED_PRODUCTS(null, "Sponsored products", "Stores pay to show products in sponsored places."),
    PRODUCT_IMPORT(null, "Bulk product import", "Stores add many products at once from a CSV file."),
    RECOMMENDATIONS(null, "Product recommendations", "Bought together, similar, trending and personal picks."),
    BACK_IN_STOCK_ALERTS(null, "Back-in-stock alerts", "Customers ask to be told when a sold-out option is back."),
    CART_REMINDERS(null, "Cart reminders", "Customers are reminded of a cart they left.");

    private final Feature requires;
    private final String label;
    private final String description;

    Feature(Feature requires, String label, String description) {
        this.requires = requires;
        this.label = label;
        this.description = description;
    }

    /** The name people see, e.g. in "... is not included in this marketplace's plan". */
    public String label() {
        return label;
    }

    public Feature requires() {
        return requires;
    }

    public String description() {
        return description;
    }
}
