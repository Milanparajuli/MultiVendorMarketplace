package com.multivendor.marketplace.catalog.review;

import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A store's part of an order was delivered: its customer may now review those products. */
@Component
public class PurchaseDeliveredHandler implements EventHandler {

    private final ReviewService reviews;
    private final JsonMapper json;

    public PurchaseDeliveredHandler(ReviewService reviews, JsonMapper json) {
        this.reviews = reviews;
        this.json = json;
    }

    @Override
    public String source() {
        return "order-service";
    }

    @Override
    public String eventType() {
        return "order.vendor-order-delivered";
    }

    @Override
    public void handle(EventEnvelope event) {
        Delivered d = json.treeToValue(event.payload(), Delivered.class);
        if (d.customerId() == null || d.productIds() == null || d.productIds().isEmpty()) {
            return; // an event from before reviews existed
        }
        reviews.recordPurchase(d.customerId(), d.productIds(), d.vendorOrderId(), d.reviewerName() == null ? "Customer" : d.reviewerName(), d.deliveredAt());
    }

    record Delivered(UUID vendorOrderId, UUID customerId, String reviewerName, List<UUID> productIds, Instant deliveredAt) {
    }
}
