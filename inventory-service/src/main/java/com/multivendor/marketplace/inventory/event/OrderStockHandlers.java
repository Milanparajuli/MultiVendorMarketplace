package com.multivendor.marketplace.inventory.event;

import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.inventory.reservation.ReservationService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Stock effects of order changes after checkout, sent by order-service through its outbox: payment completed
 * (the hold stops expiring), parts cancelled (held stock goes back on sale), a part dispatched (units leave).
 * Each acts only on lines still held, so repeated, late or out-of-order events change nothing twice.
 */
@Configuration(proxyBeanMethods = false)
public class OrderStockHandlers {

    @Bean
    EventHandler orderPaymentCompletedHandler(ReservationService reservations, JsonMapper json) {
        return handler("order.payment-completed", event -> reservations.confirmHeld(read(json, event).reference()));
    }

    @Bean
    EventHandler orderStockReleasedHandler(ReservationService reservations, JsonMapper json) {
        return handler("order.stock-released", event -> {
            StockReference ref = read(json, event);
            reservations.releaseHeld(ref.reference(), ref.variantIdSet(),
                    ref.reason() == null || ref.reason().isBlank() ? "Order cancelled" : ref.reason());
        });
    }

    @Bean
    EventHandler orderVendorOrderDispatchedHandler(ReservationService reservations, JsonMapper json) {
        return handler("order.vendor-order-dispatched", event -> {
            StockReference ref = read(json, event);
            if (!ref.variantIdSet().isEmpty()) {
                reservations.dispatchHeld(ref.reference(), ref.variantIdSet());
            }
        });
    }

    private static StockReference read(JsonMapper json, EventEnvelope event) {
        return json.treeToValue(event.payload(), StockReference.class);
    }

    private static EventHandler handler(String type, Consumer<EventEnvelope> action) {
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
                action.accept(event);
            }
        };
    }

    /** @param reference the customer order number used as the reservation reference */
    record StockReference(String reference, List<UUID> variantIds, String reason) {

        Set<UUID> variantIdSet() {
            return variantIds == null ? Set.of() : Set.copyOf(variantIds);
        }
    }
}
