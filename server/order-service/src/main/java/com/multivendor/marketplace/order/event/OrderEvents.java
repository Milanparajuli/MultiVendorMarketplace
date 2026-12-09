package com.multivendor.marketplace.order.event;

import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import com.multivendor.marketplace.order.orders.CustomerOrder;
import com.multivendor.marketplace.order.orders.VendorOrder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Events order-service publishes. Stock effects after checkout (confirm, release, dispatch) go to inventory this
 * way, from the same transaction as the order change, so stock can never disagree with the order for long and a
 * failed delivery is retried.
 */
@Component
public class OrderEvents {

    public static final String PLACED = "order.placed";
    public static final String PAYMENT_COMPLETED = "order.payment-completed";
    public static final String STOCK_RELEASED = "order.stock-released";
    public static final String VENDOR_ORDER_DISPATCHED = "order.vendor-order-dispatched";
    public static final String VENDOR_ORDER_DELIVERED = "order.vendor-order-delivered";

    private final OutboxPublisher outbox;

    public OrderEvents(OutboxPublisher outbox) {
        this.outbox = outbox;
    }

    public void placed(CustomerOrder order) {
        outbox.publish(PLACED, order.getId(), new OrderPlaced(order.getId(), order.getOrderNumber(), order.getCustomerId(),
                order.getTotalPayable(), order.getPaymentMethod().name(), order.getPlacedAt()));
    }

    /** Fully paid: the stock hold must no longer expire. */
    public void paymentCompleted(CustomerOrder order) {
        outbox.publish(PAYMENT_COMPLETED, order.getId(), new StockReference(order.getOrderNumber(), List.of()));
    }

    /** Stock held for these variants goes back on sale; empty means all of the order's lines. */
    public void stockReleased(CustomerOrder order, Set<UUID> variantIds, String reason) {
        outbox.publish(STOCK_RELEASED, order.getId(), new StockReleased(order.getOrderNumber(), List.copyOf(variantIds), reason));
    }

    /** Checkout failed after stock was held: release the whole hold. */
    public void checkoutAbandoned(String reference) {
        outbox.publish(STOCK_RELEASED, reference, new StockReleased(reference, List.of(), "Checkout did not complete."));
    }

    public void dispatched(VendorOrder vendorOrder) {
        outbox.publish(VENDOR_ORDER_DISPATCHED, vendorOrder.getId(),
                new StockReference(vendorOrder.getCustomerOrder().getOrderNumber(), List.copyOf(vendorOrder.variantIds())));
    }

    /** Starts the return window; finance will count earnings from here (guide 10.6). */
    public void delivered(VendorOrder vendorOrder) {
        outbox.publish(VENDOR_ORDER_DELIVERED, vendorOrder.getId(), new VendorOrderDelivered(vendorOrder.getId(),
                vendorOrder.getOrderNumber(), vendorOrder.getVendorId(), vendorOrder.getDeliveredAt()));
    }

    public record OrderPlaced(UUID orderId, String orderNumber, UUID customerId, BigDecimal totalPayable, String paymentMethod,
                              Instant placedAt) {
    }

    /** @param reference the inventory reservation reference: the customer order number */
    public record StockReference(String reference, List<UUID> variantIds) {
    }

    public record StockReleased(String reference, List<UUID> variantIds, String reason) {
    }

    public record VendorOrderDelivered(UUID vendorOrderId, String orderNumber, UUID vendorId, Instant deliveredAt) {
    }
}
