package com.multivendor.marketplace.finance.event;

import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * A store's sponsored placement was approved: its fee is deducted from the store's next settlement as an ADVERTISING
 * adjustment. The fee counts as marketplace service income like commission, so the statement charges VAT on it at the
 * marketplace's VAT rate and the commission invoice includes it. Once per sponsorship (source id is unique).
 */
@Component
public class SponsorshipHandler implements EventHandler {

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final FinanceEvents events;

    public SponsorshipHandler(JdbcClient jdbc, JsonMapper json, FinanceEvents events) {
        this.jdbc = jdbc;
        this.json = json;
        this.events = events;
    }

    @Override
    public String source() {
        return "catalog-service";
    }

    @Override
    public String eventType() {
        return "catalog.sponsorship-approved";
    }

    @Override
    public void handle(EventEnvelope event) {
        Approved a = json.treeToValue(event.payload(), Approved.class);
        if (a.fee().signum() <= 0) {
            return;
        }
        UUID id = UuidV7.generate();
        String description = "Sponsored listing: " + abbreviate(a.title()) + ", " + a.days() + " day" + (a.days() == 1 ? "" : "s");
        int inserted = jdbc.sql("""
                        insert into adjustments (id, vendor_id, vendor_name, kind, earning, commission, source_id, description, created_by, created_at)
                        values (:id, :v, :name, 'ADVERTISING', :earning, :fee, :source, :description, 'system', :at)
                        on conflict (source_id) do nothing""")
                .param("id", id).param("v", a.vendorId()).param("name", a.vendorName()).param("earning", a.fee().negate())
                .param("fee", a.fee()).param("source", "sponsorship:" + a.sponsorshipId()).param("description", description)
                .param("at", Timestamp.from(a.approvedAt())).update();
        if (inserted > 0) {
            events.adjustmentRecorded(new FinanceEvents.AdjustmentRecorded(id, a.vendorId(), a.vendorName(), "ADVERTISING",
                    a.fee().negate(), description, a.approvedAt()));
        }
    }

    private static String abbreviate(String s) {
        return s.length() > 200 ? s.substring(0, 197) + "..." : s;
    }

    record Approved(UUID sponsorshipId, UUID vendorId, String vendorName, UUID productId, String title, int days, BigDecimal fee,
                    BigDecimal vat, Instant approvedAt) {
    }
}
