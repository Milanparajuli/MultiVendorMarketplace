package com.multivendor.marketplace.payment.refund;

import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.UUID;

/** order-service says an order costs less than was paid for it: list what has to go back. */
@Component
public class RefundDueHandler implements EventHandler {

    private final RefundService refunds;
    private final JsonMapper json;

    public RefundDueHandler(RefundService refunds, JsonMapper json) {
        this.refunds = refunds;
        this.json = json;
    }

    @Override
    public String eventType() {
        return "order.refund-due";
    }

    @Override
    public String source() {
        return "order-service";
    }

    @Override
    public void handle(EventEnvelope event) {
        RefundDue d = json.treeToValue(event.payload(), RefundDue.class);
        refunds.due(d.orderId(), d.totalPayable(), d.reason());
    }

    record RefundDue(UUID orderId, BigDecimal totalPayable, String reason) {
    }
}
