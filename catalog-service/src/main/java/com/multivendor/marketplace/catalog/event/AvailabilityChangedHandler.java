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
    private final com.multivendor.marketplace.catalog.discovery.StockAlerts alerts;
    private final com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements;

    public AvailabilityChangedHandler(JdbcClient jdbc, JsonMapper json, com.multivendor.marketplace.catalog.discovery.StockAlerts alerts,
                                      com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements) {
        this.entitlements = entitlements;
        this.jdbc = jdbc;
        this.json = json;
        this.alerts = alerts;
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
        // Was it sold out before this news? Then customers waiting for it are told it is back.
        boolean wasOut = jdbc.sql("""
                        select not coalesce((select in_stock from product_variants where id = :v),
                                            (select in_stock from products where id = :v and not has_variants), true)""")
                .param("v", availability.variantId()).query(Boolean.class).single();
        int changed = jdbc.sql("""
                        update product_variants set in_stock = :inStock, stock_as_of = :asOf
                        where id = :variantId and (stock_as_of is null or stock_as_of < :asOf)
                        """)
                .param("inStock", availability.inStock()).param("asOf", Timestamp.from(event.occurredAt()))
                .param("variantId", availability.variantId())
                .update();
        // A simple product's stock item is the product itself.
        changed += jdbc.sql("""
                        update products set in_stock = :inStock, stock_as_of = :asOf
                        where id = :variantId and not has_variants and (stock_as_of is null or stock_as_of < :asOf)
                        """)
                .param("inStock", availability.inStock()).param("asOf", Timestamp.from(event.occurredAt()))
                .param("variantId", availability.variantId())
                .update();
        if (changed > 0 && wasOut && availability.inStock()) {
            if (entitlements.has(com.multivendor.marketplace.shared.kernel.tenant.Feature.BACK_IN_STOCK_ALERTS)) {
                alerts.backInStock(availability.variantId());
            }
        }
    }

    record Availability(UUID variantId, boolean inStock) {
    }
}
