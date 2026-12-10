package com.multivendor.marketplace.catalog.event;

import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.util.UUID;

/** Shows a variant as in or out of stock; an older event never overrides a newer one. */
@Component
public class AvailabilityChangedHandler implements EventHandler {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public AvailabilityChangedHandler(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public String source() {
        return "inventory-service";
    }

    @Override
    public String eventType() {
        return "inventory.availability-changed";
    }

    @Override
    public void handle(EventEnvelope event) {
        Availability availability = json.treeToValue(event.payload(), Availability.class);
        jdbc.sql("""
                        update product_variants set in_stock = :inStock, stock_as_of = :asOf
                        where id = :variantId and (stock_as_of is null or stock_as_of < :asOf)
                        """)
                .param("inStock", availability.inStock()).param("asOf", Timestamp.from(event.occurredAt()))
                .param("variantId", availability.variantId())
                .update();
        // A simple product's stock item is the product itself.
        jdbc.sql("""
                        update products set in_stock = :inStock, stock_as_of = :asOf
                        where id = :variantId and not has_variants and (stock_as_of is null or stock_as_of < :asOf)
                        """)
                .param("inStock", availability.inStock()).param("asOf", Timestamp.from(event.occurredAt()))
                .param("variantId", availability.variantId())
                .update();
    }

    record Availability(UUID variantId, boolean inStock) {
    }
}
