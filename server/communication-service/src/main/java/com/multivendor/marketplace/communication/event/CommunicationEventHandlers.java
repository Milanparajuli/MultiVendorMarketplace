package com.multivendor.marketplace.communication.event;

import com.multivendor.marketplace.communication.event.EventPayloads.*;
import com.multivendor.marketplace.communication.notify.NotificationKind;
import com.multivendor.marketplace.communication.notify.NotificationRequests;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import java.util.HashMap;
import java.util.Map;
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
            if (p.vendorOrders() != null) {
                for (StorePart part : p.vendorOrders()) {
                    requests.toStore(e.id(), NotificationKind.NEW_STORE_ORDER, part.vendorId(), "MANAGE_ORDERS",
                            Map.of("orderNumber", p.orderNumber(), "vendorId", part.vendorId(), "vendorOrderId", part.vendorOrderId()));
                }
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
    EventHandler lowStock(NotificationRequests requests, JsonMapper json) {
        return handler("inventory.low-stock", "inventory-service", json, LowStock.class, (e, p) ->
                requests.toStore(e.id(), NotificationKind.LOW_STOCK, p.vendorId(), "MANAGE_INVENTORY",
                        Map.of("vendorId", p.vendorId(), "sku", p.sku(), "available", p.available())));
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
