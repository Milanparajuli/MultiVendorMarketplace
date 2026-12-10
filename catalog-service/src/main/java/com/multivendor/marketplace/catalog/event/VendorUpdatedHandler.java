package com.multivendor.marketplace.catalog.event;

import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.util.UUID;

/** Keeps the newest vendor snapshot; older or repeated snapshots are ignored. */
@Component
public class VendorUpdatedHandler implements EventHandler {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public VendorUpdatedHandler(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public String source() {
        return "vendor-service";
    }

    @Override
    public String eventType() {
        return "vendor.updated";
    }

    @Override
    public void handle(EventEnvelope event) {
        Snapshot vendor = json.treeToValue(event.payload(), Snapshot.class);
        jdbc.sql("""
                        insert into vendor_states (vendor_id, status, slug, display_name, as_of)
                        values (:vendorId, :status, :slug, :displayName, :asOf)
                        on conflict (vendor_id) do update
                        set status = excluded.status, slug = excluded.slug, display_name = excluded.display_name,
                            as_of = excluded.as_of
                        where vendor_states.as_of < excluded.as_of
                        """)
                .param("vendorId", vendor.vendorId()).param("status", vendor.status()).param("slug", vendor.slug())
                .param("displayName", vendor.displayName()).param("asOf", Timestamp.from(event.occurredAt()))
                .update();
    }

    record Snapshot(UUID vendorId, String status, String slug, String displayName) {
    }
}
