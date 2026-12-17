package com.multivendor.marketplace.communication.notify;

/**
 * Everything users can be told, and whether it is also emailed (every kind goes to the in-app list and, when push is
 * set up, to the user's devices). The wording is in {@link NotificationContent}.
 */
public enum NotificationKind {
    // customers
    ORDER_PLACED(true, "View order"),
    ORDER_ACCEPTED(false, "View order"),
    ORDER_DISPATCHED(true, "Track order"),
    ORDER_DELIVERED(true, "View order"),
    DELIVERY_FAILED(true, "View order"),
    ORDER_CANCELLED(true, "View order"),
    PAYMENT_VERIFIED(true, "View order"),
    PAYMENT_REJECTED(true, "View order"),
    RETURN_APPROVED(true, "View order"),
    RETURN_REJECTED(true, "View order"),
    REFUND_SENT(true, "View order"),
    BACK_IN_STOCK(true, "Buy now"),
    QUESTION_ANSWERED(false, "See the answer"),
    CART_REMINDER(true, "Go to cart"),
    // store teams
    NEW_STORE_ORDER(true, "Open order"),
    STORE_ORDER_CANCELLED(true, "Open order"),
    PRODUCT_APPROVED(true, "View product"),
    PRODUCT_REJECTED(true, "Edit product"),
    PRODUCT_REMOVED(true, "View product"),
    LOW_STOCK(false, "Open stock"),
    QUESTION_ASKED(false, "Answer"),
    STATEMENT_APPROVED(true, "Open statement"),
    PAYOUT_SENT(true, "Open statement"),
    PAYOUT_FAILED(true, "Open earnings"),
    // store owners
    STORE_APPROVED(true, "Open your store"),
    STORE_NEEDS_INFO(true, "Update application"),
    STORE_REJECTED(true, "View application"),
    STORE_SUSPENDED(true, "Open your store"),
    STORE_REINSTATED(true, "Open your store"),
    STORE_TERMINATED(true, "View store"),
    // marketplace staff (by role)
    PAYMENT_AWAITING_CHECK(true, "Check payments", true),
    STORE_APPLICATION_RECEIVED(true, "Review application", true),
    ORDER_LIMIT(true, "Open orders", true),
    /** Off until the marketplace asks for it. */
    LOW_STOCK_ADMIN(true, "Open stock report", false),
    // everyone
    PASSWORD_CHANGED(true, "Review security"),
    /** An offer or announcement from the marketplace (campaigns; in the app only). */
    CAMPAIGN(false, "Open");

    private final boolean email;
    private final String button;

    private final Boolean staffDefault;

    NotificationKind(boolean email, String button) {
        this.email = email;
        this.button = button;
        this.staffDefault = null;
    }

    /** A kind sent to marketplace staff, which the marketplace can switch off (AlertSettings). */
    NotificationKind(boolean email, String button, boolean onByDefault) {
        this.email = email;
        this.button = button;
        this.staffDefault = onByDefault;
    }

    public boolean staff() {
        return staffDefault != null;
    }

    public boolean onByDefault() {
        return Boolean.TRUE.equals(staffDefault);
    }

    /** The label of the email's button that opens the notification's link. */
    public String button() {
        return button;
    }

    public boolean emailed() {
        return email;
    }
}
