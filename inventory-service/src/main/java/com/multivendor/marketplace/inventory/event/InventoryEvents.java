package com.multivendor.marketplace.inventory.event;

import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import com.multivendor.marketplace.inventory.stock.StockLevels;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Events published by inventory. Only real changes are published, to keep the traffic proportional. */
@Component
public class InventoryEvents {

    /** The catalogue shows a variant as in or out of stock; sent when available crosses zero. */
    public static final String AVAILABILITY_CHANGED = "inventory.availability-changed";
    /** For vendor alerts (guide 5.7); sent when available drops to or below the vendor's threshold. */
    public static final String LOW_STOCK = "inventory.low-stock";
    /** For orders: an unpaid order's hold ran out and its items are back on sale (guide 5.4). */
    public static final String RESERVATION_EXPIRED = "inventory.reservation-expired";

    private final OutboxPublisher outbox;

    public InventoryEvents(OutboxPublisher outbox) {
        this.outbox = outbox;
    }

    public void stockChanged(StockLevels before, StockLevels after) {
        if ((before.available() > 0) != (after.available() > 0)) {
            outbox.publish(AVAILABILITY_CHANGED, after.variantId(),
                    new AvailabilityChanged(after.variantId(), after.productId(), after.available() > 0));
        }
        int threshold = after.lowStockThreshold();
        if (threshold > 0 && before.available() > threshold && after.available() <= threshold) {
            outbox.publish(LOW_STOCK, after.variantId(),
                    new LowStock(after.variantId(), after.vendorId(), after.sku(), after.available(), threshold));
        }
    }

    public void reservationExpired(UUID reservationId, String reference) {
        outbox.publish(RESERVATION_EXPIRED, reservationId, new ReservationExpired(reservationId, reference));
    }

    public record AvailabilityChanged(UUID variantId, UUID productId, boolean inStock) {
    }

    public record LowStock(UUID variantId, UUID vendorId, String sku, int available, int threshold) {
    }

    public record ReservationExpired(UUID reservationId, String reference) {
    }
}
