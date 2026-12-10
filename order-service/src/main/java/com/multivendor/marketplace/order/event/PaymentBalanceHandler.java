package com.multivendor.marketplace.order.event;

import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.order.orders.OrderService;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * payment-service's running totals for an order. Totals are absolute and numbered, so a late or repeated event
 * changes nothing.
 */
@Component
public class PaymentBalanceHandler implements EventHandler {

    private final OrderService orders;
    private final JsonMapper json;

    public PaymentBalanceHandler(OrderService orders, JsonMapper json) {
        this.orders = orders;
        this.json = json;
    }

    @Override
    public String eventType() {
        return "payment.balance-changed";
    }

    @Override
    public String source() {
        return "payment-service";
    }

    @Override
    public void handle(EventEnvelope event) {
        BalanceChanged b = json.treeToValue(event.payload(), BalanceChanged.class);
        orders.paymentsChanged(b.orderId(), b.verifiedPaid(), b.refunded(), b.sequence());
    }

    record BalanceChanged(UUID orderId, BigDecimal verifiedPaid, BigDecimal refunded, long sequence) {
    }
}
