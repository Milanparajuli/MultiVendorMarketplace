package com.multivendor.marketplace.finance.event;

import com.multivendor.marketplace.finance.earning.Earnings;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/** order-service facts that move a store's earnings between stages. */
@Configuration(proxyBeanMethods = false)
public class OrderEventHandlers {

    record StorePart(UUID vendorOrderId, UUID vendorId, String vendorName, String vendorOrderNumber, BigDecimal goodsSubtotal,
                     BigDecimal commission) {
    }

    record Placed(UUID orderId, Instant placedAt, String paymentMethod, List<StorePart> vendorOrders) {
    }

    record Line(BigDecimal lineTotal, BigDecimal commission, Instant returnWindowEndsAt) {
    }

    record Delivered(UUID vendorOrderId, String orderNumber, UUID vendorId, String vendorName, UUID customerOrderId, Instant deliveredAt,
                     List<Line> lines) {
    }

    record StatusChanged(UUID orderId, UUID vendorOrderId, UUID vendorId, String vendorName, String status) {
    }

    record Returned(UUID returnId, UUID vendorOrderId, UUID vendorId, String vendorOrderNumber, BigDecimal goodsAmount,
                    BigDecimal commissionAmount) {
    }

    @Bean
    EventHandler orderPlacedHandler(Earnings earnings, JsonMapper json) {
        return handler("order.placed", event -> {
            Placed p = json.treeToValue(event.payload(), Placed.class);
            for (StorePart part : p.vendorOrders()) {
                if (part.goodsSubtotal() == null) {
                    continue; // published before amounts were added to the event
                }
                earnings.placed(part.vendorOrderId(), part.vendorId(), part.vendorName(), p.orderId(), part.vendorOrderNumber(),
                        part.goodsSubtotal(), part.commission(), p.placedAt(), p.paymentMethod());
            }
        });
    }

    @Bean
    EventHandler orderDeliveredHandler(Earnings earnings, JsonMapper json) {
        return handler("order.vendor-order-delivered", event -> {
            Delivered d = json.treeToValue(event.payload(), Delivered.class);
            if (d.lines() == null) {
                return;
            }
            BigDecimal goods = d.lines().stream().map(Line::lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal commission = d.lines().stream().map(Line::commission).reduce(BigDecimal.ZERO, BigDecimal::add);
            Instant holdUntil = d.lines().stream().map(Line::returnWindowEndsAt).filter(Objects::nonNull).max(Comparator.naturalOrder())
                    .orElse(d.deliveredAt());
            earnings.delivered(d.vendorOrderId(), d.vendorId(), d.vendorName(), d.customerOrderId(), d.orderNumber(), goods, commission,
                    d.deliveredAt(), holdUntil);
        });
    }

    @Bean
    EventHandler orderStatusHandler(Earnings earnings, JsonMapper json) {
        return handler("order.vendor-order-status-changed", event -> {
            StatusChanged s = json.treeToValue(event.payload(), StatusChanged.class);
            if ("REJECTED".equals(s.status()) || "CANCELLED".equals(s.status())) {
                earnings.cancelled(s.vendorOrderId(), s.vendorId(), s.vendorName(), s.orderId(), null);
            }
        });
    }

    @Bean
    EventHandler orderPaidHandler(Earnings earnings) {
        return handler("order.payment-completed", event -> earnings.paid(UUID.fromString(event.aggregateId()), event.occurredAt()));
    }

    @Bean
    EventHandler returnReceivedHandler(Earnings earnings, JsonMapper json) {
        return handler("order.return-received", event -> {
            Returned r = json.treeToValue(event.payload(), Returned.class);
            earnings.returned(r.returnId(), r.vendorOrderId(), r.vendorId(), r.vendorOrderNumber(), r.goodsAmount(), r.commissionAmount());
        });
    }

    private static EventHandler handler(String type, Consumer<EventEnvelope> body) {
        return new EventHandler() {
            @Override
            public String eventType() {
                return type;
            }

            @Override
            public String source() {
                return "order-service";
            }

            @Override
            public void handle(EventEnvelope event) {
                body.accept(event);
            }
        };
    }
}
