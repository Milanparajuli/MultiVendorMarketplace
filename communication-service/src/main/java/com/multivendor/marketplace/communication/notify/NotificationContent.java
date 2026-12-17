package com.multivendor.marketplace.communication.notify;

import tools.jackson.databind.JsonNode;

/**
 * What a notification says. Plain text only (the app must render it as text). {@code link} is a path in the web app:
 * {@code /account/...} for customers, {@code /seller/{vendorId}/...} for store teams.
 */
public record NotificationContent(String title, String body, String link) {

    public static NotificationContent of(NotificationKind kind, JsonNode p) {
        String order = t(p, "orderNumber");
        String store = t(p, "store");
        String reason = t(p, "reason");
        String customerOrder = "/account/orders/" + t(p, "orderId");
        String storeOrder = "/seller/" + t(p, "vendorId") + "/orders/" + t(p, "vendorOrderId");
        String storeHome = "/seller/" + t(p, "vendorId");
        String product = storeHome + "/products/" + t(p, "productId");
        return switch (kind) {
            case ORDER_PLACED -> new NotificationContent("Order " + order + " placed",
                    "Thank you! We received your order of Rs " + t(p, "total") + ".", customerOrder);
            case ORDER_ACCEPTED -> new NotificationContent("Order " + order + " accepted",
                    store + " accepted your order and is preparing it.", customerOrder);
            case ORDER_DISPATCHED -> new NotificationContent("Order " + order + " is on its way",
                    store + " handed your parcel to the courier.", customerOrder);
            case ORDER_DELIVERED -> new NotificationContent("Order " + order + " delivered",
                    "Your parcel from " + store + " was delivered. We hope you enjoy it.", customerOrder);
            case DELIVERY_FAILED -> new NotificationContent("Delivery of order " + order + " failed",
                    "The courier could not deliver your parcel from " + store + ": " + reason + ". It will be tried again.",
                    customerOrder);
            case ORDER_CANCELLED -> new NotificationContent("Order " + order + " cancelled",
                    "Your items from " + store + " were cancelled: " + reason + ". Anything you paid for them is refunded.",
                    customerOrder);
            case PAYMENT_VERIFIED -> new NotificationContent("Payment received for order " + order,
                    "We received your payment of Rs " + t(p, "amount") + ".", customerOrder);
            case PAYMENT_REJECTED -> new NotificationContent("Payment for order " + order + " not found",
                    "We could not find your payment of Rs " + t(p, "amount") + ": " + reason + ". Please check and report it again.",
                    customerOrder);
            case RETURN_APPROVED -> new NotificationContent("Return approved for order " + order,
                    store + " approved your return. Send the item back; your refund follows when it arrives.", customerOrder);
            case RETURN_REJECTED -> new NotificationContent("Return not approved for order " + order,
                    store + " did not approve your return: " + reason + ".", customerOrder);
            case REFUND_SENT -> new NotificationContent("Refund sent for order " + order,
                    "We refunded Rs " + t(p, "amount") + " to you" + (t(p, "channel").isEmpty() ? "" : " by " + t(p, "channel").replace('_', ' ').toLowerCase())
                            + ".", customerOrder);
            case STATEMENT_APPROVED -> new NotificationContent("Settlement " + t(p, "settlementNumber") + " approved",
                    "Your statement is approved; a commission tax invoice of Rs " + t(p, "commission") + " plus VAT Rs " + t(p, "vat")
                            + " is issued. Payment follows.", storeHome + "/earnings/statements/" + t(p, "statementId"));
            case PAYOUT_SENT -> new NotificationContent("Payout of Rs " + t(p, "net") + " sent",
                    "We paid Rs " + t(p, "net") + " (Rs " + t(p, "gross") + " less TDS Rs " + t(p, "tds") + ") by "
                            + t(p, "method").replace('_', ' ').toLowerCase() + ", reference " + t(p, "reference") + ".",
                    storeHome + "/earnings/statements/" + t(p, "statementId"));
            case PAYOUT_FAILED -> new NotificationContent("Payout of Rs " + t(p, "net") + " failed",
                    "Your payout could not be completed: " + reason + ". Check your payout account; it will be paid again.",
                    storeHome + "/earnings");
            case PAYMENT_AWAITING_CHECK -> new NotificationContent("Payment for order " + order + " waiting over a day",
                    "A " + t(p, "method").replace('_', ' ').toLowerCase() + " payment of Rs " + t(p, "amount")
                            + " has not been verified yet. Check it so the order can go ahead.", "/admin/payments/manual");
            case BACK_IN_STOCK -> new NotificationContent("Back in stock: " + t(p, "title"),
                    "\"" + t(p, "title") + "\"" + (t(p, "variant").isEmpty() ? "" : " (" + t(p, "variant") + ")")
                            + " is available again. Order soon; stock may be limited.", "/products/" + t(p, "slug"));
            case QUESTION_ANSWERED -> new NotificationContent("Your question was answered",
                    "The store answered your question about \"" + t(p, "title") + "\".", "/products/" + t(p, "slug") + "#questions");
            case CART_REMINDER -> new NotificationContent("You left something in your cart",
                    t(p, "items") + " item" + ("1".equals(t(p, "items")) ? " is" : "s are") + " waiting in your cart (Rs " + t(p, "subtotal")
                            + "). Complete your order before they sell out.", "/cart");
            case QUESTION_ASKED -> new NotificationContent("New question about " + t(p, "title"),
                    "A customer asked: \"" + t(p, "question") + "\"", storeHome + "/questions");
            case CAMPAIGN -> new NotificationContent(t(p, "title"), t(p, "body"), t(p, "link").isEmpty() ? null : t(p, "link"));
            case NEW_STORE_ORDER -> new NotificationContent("New order " + order,
                    "A customer ordered from your store. Accept it in time, or it is cancelled automatically.", storeOrder);
            case STORE_ORDER_CANCELLED -> new NotificationContent("Order " + order + " cancelled",
                    "This order was cancelled: " + reason + ". Do not ship it.", storeOrder);
            case PRODUCT_APPROVED -> new NotificationContent("Product approved",
                    "\"" + t(p, "title") + "\" is approved and on sale.", product);
            case PRODUCT_REJECTED -> new NotificationContent("Product not approved",
                    "\"" + t(p, "title") + "\" was not approved: " + reason + ". Edit it and submit it again.", product);
            case PRODUCT_REMOVED -> new NotificationContent("Product removed",
                    "\"" + t(p, "title") + "\" was taken off sale by the marketplace: " + reason + ".", product);
            case LOW_STOCK -> new NotificationContent("Low stock: " + t(p, "sku"),
                    "Only " + t(p, "available") + " left. Restock it before it sells out.", storeHome + "/inventory");
            case ORDER_LIMIT -> new NotificationContent("Orders today: " + t(p, "used") + " of " + t(p, "limit"),
                    t(p, "used").equals(t(p, "limit")) ? "Today's order limit is used up. Customers cannot order again until tomorrow."
                            : "You are close to today's order limit. At the limit, new orders are refused until tomorrow.",
                    "/admin/orders");
            case LOW_STOCK_ADMIN -> new NotificationContent("Low stock at " + store + ": " + t(p, "sku"),
                    store + " has only " + t(p, "available") + " of " + t(p, "sku") + " left. The stock report lists every low item.",
                    "/admin/reports?tab=stock");
            case STORE_APPROVED -> new NotificationContent("Your store is approved",
                    store + " is approved. Add products and start selling.", storeHome);
            case STORE_NEEDS_INFO -> new NotificationContent("Your application needs changes",
                    "The marketplace asks for more about " + store + ": " + reason + ". Update the application and resubmit it.",
                    storeHome);
            case STORE_REJECTED -> new NotificationContent("Your application was not approved",
                    "The application for " + store + " was not approved: " + reason + ".", storeHome);
            case STORE_SUSPENDED -> new NotificationContent("Your store is suspended",
                    store + " is suspended: " + reason + ". Its products are hidden until the marketplace reinstates it.",
                    storeHome);
            case STORE_REINSTATED -> new NotificationContent("Your store is open again",
                    store + " is reinstated and its products are back on sale.", storeHome);
            case STORE_TERMINATED -> new NotificationContent("Your store is closed",
                    store + " was closed by the marketplace: " + reason + ".", storeHome);
            case STORE_APPLICATION_RECEIVED -> "true".equals(t(p, "resubmitted"))
                    ? new NotificationContent("Application resubmitted: " + store,
                            store + " has updated its application after your request. Review it and decide.",
                            "/admin/stores/" + t(p, "vendorId"))
                    : new NotificationContent("New store application: " + store,
                            store + " has applied to sell on the marketplace. Review the application and approve it, ask for "
                                    + "more information or reject it.", "/admin/stores/" + t(p, "vendorId"));
            case PASSWORD_CHANGED -> new NotificationContent("Your password was changed",
                    "Your password was just changed and every device was signed out. If this was not you, reset your password "
                            + "now and contact the marketplace.", "/account/security");
        };
    }

    private static String t(JsonNode p, String field) {
        JsonNode v = p.get(field);
        return v == null || v.isNull() ? "" : v.asString();
    }
}
