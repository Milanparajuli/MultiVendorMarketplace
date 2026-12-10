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
    // store teams
    NEW_STORE_ORDER(true, "Open order"),
    STORE_ORDER_CANCELLED(true, "Open order"),
    PRODUCT_APPROVED(true, "View product"),
    PRODUCT_REJECTED(true, "Edit product"),
    PRODUCT_REMOVED(true, "View product"),
    LOW_STOCK(false, "Open stock"),
    // store owners
    STORE_APPROVED(true, "Open your store"),
    STORE_NEEDS_INFO(true, "Update application"),
    STORE_REJECTED(true, "View application"),
    STORE_SUSPENDED(true, "Open your store"),
    STORE_REINSTATED(true, "Open your store"),
    STORE_TERMINATED(true, "View store"),
    // everyone
    PASSWORD_CHANGED(true, "Review security");

    private final boolean email;
    private final String button;

    NotificationKind(boolean email, String button) {
        this.email = email;
        this.button = button;
    }

    /** The label of the email's button that opens the notification's link. */
    public String button() {
        return button;
    }

    public boolean emailed() {
        return email;
    }
}
