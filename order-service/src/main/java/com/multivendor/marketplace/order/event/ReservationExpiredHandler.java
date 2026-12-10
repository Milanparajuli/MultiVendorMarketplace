package com.multivendor.marketplace.order.event;

import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.order.orders.CustomerOrderRepository;
import com.multivendor.marketplace.order.orders.OrderWorkflow;
import com.multivendor.marketplace.order.orders.OrderWorkflow.Party;
import com.multivendor.marketplace.order.orders.VendorOrder;
import com.multivendor.marketplace.order.orders.VendorOrderStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * inventory released an unpaid hold (its safety net after the payment deadline). If the order is still waiting for
 * payment, it is cancelled the same way the payment deadline would have; a paid or cancelled order is left alone.
 */
@Component
public class ReservationExpiredHandler implements EventHandler {

    private final CustomerOrderRepository orders;
    private final OrderWorkflow workflow;
    private final JsonMapper json;

    public ReservationExpiredHandler(CustomerOrderRepository orders, OrderWorkflow workflow, JsonMapper json) {
        this.orders = orders;
        this.workflow = workflow;
        this.json = json;
    }

    @Override
    public String eventType() {
        return "inventory.reservation-expired";
    }

    @Override
    public String source() {
        return "inventory-service";
    }

    @Override
    public void handle(EventEnvelope event) {
        String reference = json.treeToValue(event.payload(), Expired.class).reference();
        orders.findByOrderNumber(reference).ifPresent(order -> {
            if (order.getPaymentMethod().prepaid() && !order.getPaymentStatus().coversPayable()) {
                List<VendorOrder> open = order.getVendorOrders().stream().filter(v -> v.getStatus().beforeDispatch()).toList();
                if (!open.isEmpty()) {
                    workflow.end(order, open, VendorOrderStatus.CANCELLED, Party.SYSTEM, "Payment was not received in time.", "system");
                }
            }
        });
    }

    record Expired(String reference) {
    }
}
