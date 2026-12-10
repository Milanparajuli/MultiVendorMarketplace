package com.multivendor.marketplace.inventory.event;

import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.util.UUID;

/** Opens an empty stock record for every new catalogue variant. Safe to receive twice. */
@Component
public class VariantCreatedHandler implements EventHandler {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public VariantCreatedHandler(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public String source() {
        return "catalog-service";
    }

    @Override
    public String eventType() {
        return "catalog.variant-created";
    }

    @Override
    public void handle(EventEnvelope event) {
        VariantCreated variant = json.treeToValue(event.payload(), VariantCreated.class);
        Timestamp at = Timestamp.from(event.occurredAt());
        jdbc.sql("""
                        insert into stock_items (variant_id, product_id, vendor_id, sku, created_at, updated_at)
                        values (:variantId, :productId, :vendorId, :sku, :at, :at)
                        on conflict (variant_id) do nothing
                        """)
                .param("variantId", variant.variantId()).param("productId", variant.productId())
                .param("vendorId", variant.vendorId()).param("sku", variant.sku()).param("at", at)
                .update();
    }

    record VariantCreated(UUID variantId, UUID productId, UUID vendorId, String sku) {
    }
}
