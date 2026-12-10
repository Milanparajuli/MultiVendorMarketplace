package com.multivendor.marketplace.accounting.event;

import com.multivendor.marketplace.accounting.posting.SalesPostings;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** order-service and payment-service money facts, each posted once (journal entries are unique per source). */
@Configuration(proxyBeanMethods = false)
public class OrderMoneyHandlers {

    record MoneyLine(BigDecimal lineTotal, BigDecimal discountShare, BigDecimal netAmount, BigDecimal commission) {
    }

    record Delivered(UUID vendorOrderId, String orderNumber, UUID vendorId, String vendorName, UUID customerOrderId,
                     String customerOrderNumber, Instant deliveredAt, BigDecimal deliveryCharge, String buyerName, String buyerAddress,
                     String paymentMethod, List<MoneyLine> lines) {
    }

    record ReturnReceived(UUID returnId, UUID vendorId, String vendorOrderNumber, UUID customerOrderId, String customerOrderNumber,
                          BigDecimal goodsAmount, BigDecimal refundAmount, BigDecimal commissionAmount, Instant receivedAt) {
    }

    record Movement(UUID id, UUID orderId, String orderNumber, String channel, BigDecimal amount, String reference, Instant occurredAt) {
    }

    @Bean
    EventHandler vendorOrderDeliveredHandler(SalesPostings postings, com.multivendor.marketplace.accounting.invoice.Invoices invoices,
                                             JsonMapper json) {
        return handler("order.vendor-order-delivered", "order-service", event -> {
            Delivered d = json.treeToValue(event.payload(), Delivered.class);
            postings.delivered(d.vendorOrderId(), d.orderNumber(), d.vendorId(), d.vendorName(), d.customerOrderId(), d.customerOrderNumber(),
                    d.deliveredAt(), d.lines().stream()
                            .map(l -> new SalesPostings.SoldLine(l.lineTotal(), l.discountShare(), l.netAmount(), l.commission())).toList());
            BigDecimal vat = postings.deliveryCharge(d.customerOrderId(), d.customerOrderNumber(), d.deliveryCharge(), d.deliveredAt());
            invoices.delivery(d.customerOrderId(), d.customerOrderNumber(), d.buyerName(), d.buyerAddress(), d.paymentMethod(),
                    d.deliveryCharge(), vat, d.deliveredAt());
        });
    }

    @Bean
    EventHandler returnReceivedHandler(SalesPostings postings, JsonMapper json) {
        return handler("order.return-received", "order-service", event -> {
            ReturnReceived r = json.treeToValue(event.payload(), ReturnReceived.class);
            postings.returned(r.returnId(), r.vendorId(), r.vendorOrderNumber(), r.customerOrderId(), r.customerOrderNumber(),
                    r.goodsAmount(), r.refundAmount(), r.commissionAmount(), r.receivedAt());
        });
    }

    @Bean
    EventHandler paymentReceivedHandler(SalesPostings postings, JsonMapper json) {
        return handler("payment.received", "payment-service", event -> {
            Movement m = json.treeToValue(event.payload(), Movement.class);
            postings.received(m.id(), m.orderId(), m.orderNumber(), m.channel(), m.amount(), m.reference(), m.occurredAt());
        });
    }

    @Bean
    EventHandler paymentRefundedHandler(SalesPostings postings, JsonMapper json) {
        return handler("payment.refunded", "payment-service", event -> {
            Movement m = json.treeToValue(event.payload(), Movement.class);
            postings.refunded(m.id(), m.orderId(), m.orderNumber(), m.channel(), m.amount(), m.reference(), m.occurredAt());
        });
    }

    static EventHandler handler(String type, String source, java.util.function.Consumer<EventEnvelope> body) {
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
                body.accept(event);
            }
        };
    }
}
