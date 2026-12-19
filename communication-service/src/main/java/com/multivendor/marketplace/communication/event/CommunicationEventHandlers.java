package com.multivendor.marketplace.communication.event;

import com.multivendor.marketplace.communication.event.EventPayloads.*;
import com.multivendor.marketplace.communication.notify.NotificationKind;
import com.multivendor.marketplace.communication.notify.NotificationRequests;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Which events tell whom what. Each handler only records requests (see {@link NotificationRequests}); people who acted
 * themselves are not told about their own action (a customer cancelling, a store rejecting).
 */
@Configuration(proxyBeanMethods = false)
public class CommunicationEventHandlers {

    @Bean
    EventHandler orderPlaced(NotificationRequests requests, JsonMapper json) {
        return handler("order.placed", "order-service", json, OrderPlaced.class, (e, p) -> {
            requests.toUser(e.id(), NotificationKind.ORDER_PLACED, p.customerId(), Map.of("orderId", p.orderId(),
                    "orderNumber", p.orderNumber(), "total", p.totalPayable().toPlainString()));
            // Stores hear of a prepaid order once it is paid (order.ready-for-stores): until then they cannot accept it.
            if (p.vendorOrders() != null && (p.paymentMethod() == null || "CASH_ON_DELIVERY".equals(p.paymentMethod()))) {
                for (StorePart part : p.vendorOrders()) {
                    requests.toStore(e.id(), NotificationKind.NEW_STORE_ORDER, part.vendorId(), "MANAGE_ORDERS",
                            Map.of("orderNumber", p.orderNumber(), "vendorId", part.vendorId(), "vendorOrderId", part.vendorOrderId()));
                }
            }
        });
    }

    @Bean
    EventHandler readyForStores(NotificationRequests requests, JsonMapper json) {
        return handler("order.ready-for-stores", "order-service", json, ReadyForStores.class, (e, p) -> {
            for (StorePart part : p.vendorOrders()) {
                requests.toStore(e.id(), NotificationKind.NEW_STORE_ORDER, part.vendorId(), "MANAGE_ORDERS",
                        Map.of("orderNumber", p.orderNumber(), "vendorId", part.vendorId(), "vendorOrderId", part.vendorOrderId()));
            }
        });
    }

    @Bean
    EventHandler vendorOrderStatusChanged(NotificationRequests requests, JsonMapper json) {
        return handler("order.vendor-order-status-changed", "order-service", json, VendorOrderStatusChanged.class, (e, p) -> {
            Map<String, Object> params = new HashMap<>();
            params.put("orderId", p.orderId());
            params.put("orderNumber", p.orderNumber());
            params.put("vendorId", p.vendorId());
            params.put("vendorOrderId", p.vendorOrderId());
            params.put("store", p.vendorName());
            params.put("reason", p.reason() == null ? "" : p.reason());
            NotificationKind customer = switch (p.status()) {
                case "ACCEPTED" -> NotificationKind.ORDER_ACCEPTED;
                case "DISPATCHED" -> NotificationKind.ORDER_DISPATCHED;
                case "DELIVERED" -> NotificationKind.ORDER_DELIVERED;
                case "DELIVERY_FAILED" -> NotificationKind.DELIVERY_FAILED;
                case "CANCELLED", "REJECTED" -> "CUSTOMER".equals(p.by()) ? null : NotificationKind.ORDER_CANCELLED;
                default -> null;
            };
            if (customer != null) {
                requests.toUser(e.id(), customer, p.customerId(), params);
            }
            if ("CANCELLED".equals(p.status()) && !"VENDOR".equals(p.by())) {
                requests.toStore(e.id(), NotificationKind.STORE_ORDER_CANCELLED, p.vendorId(), "MANAGE_ORDERS", params);
            }
        });
    }

    @Bean
    EventHandler manualPaymentDecided(NotificationRequests requests, JsonMapper json) {
        return handler("payment.manual-payment-decided", "payment-service", json, ManualPaymentDecided.class, (e, p) -> {
            NotificationKind kind = "VERIFIED".equals(p.status()) ? NotificationKind.PAYMENT_VERIFIED : NotificationKind.PAYMENT_REJECTED;
            requests.toUser(e.id(), kind, p.customerId(), Map.of("orderId", p.orderId(), "orderNumber", p.orderNumber(),
                    "amount", p.amount().toPlainString(), "reason", p.reason() == null ? "" : p.reason()));
        });
    }

    @Bean
    EventHandler vendorStatusChanged(NotificationRequests requests, JsonMapper json) {
        return handler("vendor.status-changed", "vendor-service", json, VendorStatusChanged.class, (e, p) -> {
            if ("PENDING_REVIEW".equals(p.to())) {
                // A new or corrected application: everyone who may decide on it (MODERATOR or ADMIN).
                Map<String, Object> params = Map.of("vendorId", p.vendorId(), "store", p.displayName(),
                        "resubmitted", String.valueOf(p.from() != null));
                requests.toRole(e.id(), NotificationKind.STORE_APPLICATION_RECEIVED, "ADMIN", params);
                requests.toRole(e.id(), NotificationKind.STORE_APPLICATION_RECEIVED, "MODERATOR", params);
                return;
            }
            NotificationKind kind = switch (p.to()) {
                case "ACTIVE" -> "SUSPENDED".equals(p.from()) ? NotificationKind.STORE_REINSTATED : NotificationKind.STORE_APPROVED;
                case "NEEDS_INFO" -> NotificationKind.STORE_NEEDS_INFO;
                case "REJECTED" -> NotificationKind.STORE_REJECTED;
                case "SUSPENDED" -> NotificationKind.STORE_SUSPENDED;
                case "TERMINATED" -> NotificationKind.STORE_TERMINATED;
                default -> null;
            };
            if (kind != null) {
                requests.toUser(e.id(), kind, p.ownerUserId(), Map.of("vendorId", p.vendorId(), "store", p.displayName(),
                        "reason", p.reason() == null ? "" : p.reason()));
            }
        });
    }

    @Bean
    EventHandler productReviewed(NotificationRequests requests, JsonMapper json) {
        return handler("catalog.product-reviewed", "catalog-service", json, ProductReviewed.class, (e, p) -> {
            NotificationKind kind = switch (p.decision()) {
                case "APPROVED" -> NotificationKind.PRODUCT_APPROVED;
                case "REJECTED" -> NotificationKind.PRODUCT_REJECTED;
                default -> NotificationKind.PRODUCT_REMOVED;
            };
            requests.toStore(e.id(), kind, p.vendorId(), "MANAGE_PRODUCTS", Map.of("vendorId", p.vendorId(),
                    "productId", p.productId(), "title", p.title(), "reason", p.reason() == null ? "" : p.reason()));
        });
    }

    @Bean
    EventHandler backInStock(NotificationRequests requests, JsonMapper json) {
        return handler("catalog.back-in-stock", "catalog-service", json, BackInStock.class, (e, p) -> {
            for (UUID customer : p.customerIds()) {
                requests.toUser(e.id(), NotificationKind.BACK_IN_STOCK, customer, Map.of("productId", p.productId(), "slug", p.slug(),
                        "title", p.title(), "variant", p.variant() == null ? "" : p.variant()));
            }
        });
    }

    @Bean
    EventHandler questionAsked(NotificationRequests requests, JsonMapper json) {
        return handler("catalog.question-asked", "catalog-service", json, QuestionAsked.class, (e, p) ->
                requests.toStore(e.id(), NotificationKind.QUESTION_ASKED, p.vendorId(), "REPLY_REVIEWS", Map.of("vendorId", p.vendorId(),
                        "productId", p.productId(), "title", p.title(),
                        "question", p.question().length() > 140 ? p.question().substring(0, 137) + "..." : p.question())));
    }

    @Bean
    EventHandler questionAnswered(NotificationRequests requests, JsonMapper json) {
        return handler("catalog.question-answered", "catalog-service", json, QuestionAnswered.class, (e, p) ->
                requests.toUser(e.id(), NotificationKind.QUESTION_ANSWERED, p.customerId(), Map.of("productId", p.productId(),
                        "slug", p.slug(), "title", p.title())));
    }

    @Bean
    EventHandler cartAbandoned(NotificationRequests requests, JsonMapper json) {
        return handler("order.cart-abandoned", "order-service", json, CartAbandoned.class, (e, p) ->
                requests.toUser(e.id(), NotificationKind.CART_REMINDER, p.customerId(), Map.of("items", p.items(),
                        "subtotal", p.subtotal().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString())));
    }

    @Bean
    EventHandler dailyOrderLimit(NotificationRequests requests, JsonMapper json) {
        return handler("order.daily-limit", "order-service", json, DailyLimit.class, (e, p) ->
                requests.toRole(e.id(), NotificationKind.ORDER_LIMIT, "ADMIN", Map.of("used", p.used(), "limit", p.limit())));
    }

    @Bean
    EventHandler lowStock(NotificationRequests requests, com.multivendor.marketplace.communication.notify.AlertSettings alerts, JsonMapper json) {
        return handler("inventory.low-stock", "inventory-service", json, LowStock.class, (e, p) -> {
            Map<String, Object> params = Map.of("vendorId", p.vendorId(), "sku", p.sku(), "available", p.available());
            if (alerts.notifyStoresOfLowStock()) {
                requests.toStore(e.id(), NotificationKind.LOW_STOCK, p.vendorId(), "MANAGE_INVENTORY", params);
            }
            // Whether administrators are told is decided when it is sent (AlertSettings).
            requests.toRole(e.id(), NotificationKind.LOW_STOCK_ADMIN, "ADMIN", params);
        });
    }

    @Bean
    EventHandler returnDecided(NotificationRequests requests, JsonMapper json) {
        return handler("order.return-decided", "order-service", json, ReturnDecided.class, (e, p) ->
                requests.toUser(e.id(), "APPROVED".equals(p.status()) ? NotificationKind.RETURN_APPROVED : NotificationKind.RETURN_REJECTED,
                        p.customerId(), Map.of("orderId", p.orderId(), "orderNumber", p.orderNumber(), "store", p.vendorName(),
                                "reason", p.note() == null ? "" : p.note())));
    }

    @Bean
    EventHandler refunded(NotificationRequests requests, JsonMapper json) {
        return handler("payment.refunded", "payment-service", json, Refunded.class, (e, p) -> {
            if (p.customerId() != null) {
                requests.toUser(e.id(), NotificationKind.REFUND_SENT, p.customerId(), Map.of("orderId", p.orderId(),
                        "orderNumber", p.orderNumber(), "amount", p.amount().toPlainString(), "channel", p.channel() == null ? "" : p.channel()));
            }
        });
    }

    @Bean
    EventHandler verificationOverdue(NotificationRequests requests, JsonMapper json) {
        return handler("payment.verification-overdue", "payment-service", json, VerificationOverdue.class, (e, p) ->
                requests.toRole(e.id(), NotificationKind.PAYMENT_AWAITING_CHECK, "FINANCE", Map.of("orderNumber", p.orderNumber(),
                        "method", p.method(), "amount", p.amount().toPlainString())));
    }

    @Bean
    EventHandler statementApproved(NotificationRequests requests, JsonMapper json) {
        return handler("finance.statement-approved", "finance-service", json, StatementApproved.class, (e, p) ->
                requests.toStore(e.id(), NotificationKind.STATEMENT_APPROVED, p.vendorId(), "VIEW_FINANCE", Map.of("vendorId", p.vendorId(),
                        "statementId", p.statementId(), "settlementNumber", p.settlementNumber(),
                        "commission", p.commission().toPlainString(), "vat", p.vat().toPlainString())));
    }

    @Bean
    EventHandler payoutRecorded(NotificationRequests requests, JsonMapper json) {
        return handler("finance.payout-recorded", "finance-service", json, PayoutRecorded.class, (e, p) ->
                requests.toStore(e.id(), NotificationKind.PAYOUT_SENT, p.vendorId(), "VIEW_FINANCE", Map.of("vendorId", p.vendorId(),
                        "statementId", p.statementId(), "gross", p.gross().toPlainString(), "tds", p.tds().toPlainString(),
                        "net", p.net().toPlainString(), "method", p.method(), "reference", p.reference() == null ? "" : p.reference())));
    }

    @Bean
    EventHandler payoutFailed(NotificationRequests requests, JsonMapper json) {
        return handler("finance.payout-failed", "finance-service", json, PayoutFailed.class, (e, p) ->
                requests.toStore(e.id(), NotificationKind.PAYOUT_FAILED, p.vendorId(), "VIEW_FINANCE", Map.of("vendorId", p.vendorId(),
                        "net", p.net().toPlainString(), "reason", p.reason() == null ? "" : p.reason())));
    }

    @Bean
    EventHandler passwordChanged(NotificationRequests requests, JsonMapper json) {
        return handler("auth.password-changed", "auth-service", json, PasswordChanged.class, (e, p) ->
                requests.toUser(e.id(), NotificationKind.PASSWORD_CHANGED, p.userId(), Map.of("how", p.how())));
    }

    private static <T> EventHandler handler(String type, String source, JsonMapper json, Class<T> payload,
                                            BiConsumer<EventEnvelope, T> work) {
        return new EventHandler() {
            @Override
            public String eventType() {
                return type;
            }

            @Override
            public String source() {
                return source;
            }

            @Override
            public void handle(EventEnvelope event) {
                work.accept(event, json.treeToValue(event.payload(), payload));
            }
        };
    }
}
