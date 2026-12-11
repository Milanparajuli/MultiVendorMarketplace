package com.multivendor.marketplace.catalog.sponsor;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.catalog.discovery.ProductCards;
import com.multivendor.marketplace.catalog.discovery.Recommendations;
import com.multivendor.marketplace.catalog.event.CatalogEvents;
import com.multivendor.marketplace.catalog.query.CatalogRows.ProductCardRow;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sponsored products. The marketplace sets a flat daily rate (and VAT); a store asks to sponsor one of its live
 * products for 1-30 days; staff approve or reject. On approval the placement runs at once for the days asked, and the
 * fee plus VAT is charged to the store's next settlement (finance records it, accounting books advertising income and
 * output VAT). While running, the product fills the labelled sponsored slots of listings and the home page, rotating
 * among the running ones; the store sees how often it was shown (impressions) and opened (clicks).
 */
@Component
public class Sponsorships {

    private final JdbcClient jdbc;
    private final ProductCards cards;
    private final CatalogEvents events;
    private final AuditTrail audit;
    private final Clock clock;

    public Sponsorships(JdbcClient jdbc, ProductCards cards, CatalogEvents events, AuditTrail audit, Clock clock) {
        this.jdbc = jdbc;
        this.cards = cards;
        this.events = events;
        this.audit = audit;
        this.clock = clock;
    }

    public record Settings(boolean enabled, BigDecimal dailyRate, int vatRateBps, int maxSlots, String updatedBy, Instant updatedAt) {
    }

    /** status LIVE / ENDED are derived for APPROVED ones from the dates. */
    public record Sponsorship(UUID id, UUID vendorId, String vendorName, UUID productId, String productSlug, String productTitle,
                              int days, BigDecimal dailyRate, BigDecimal fee, BigDecimal vat, String status, Instant startsAt,
                              Instant endsAt, String reason, Instant decidedAt, long impressions, long clicks, Instant createdAt) {
    }

    /** A sponsored product card, with the sponsorship to report a click against. */
    public record SponsoredCard(UUID sponsorshipId, ProductCardRow product) {
    }

    private static final String COLUMNS = """
            s.id, s.vendor_id, s.vendor_name, s.product_id, p.slug as product_slug, p.title as product_title, s.days, s.daily_rate,
            s.fee, s.vat,
            case when s.status = 'APPROVED' and s.ends_at <= now() then 'ENDED'
                 when s.status = 'APPROVED' then 'LIVE' else s.status end as status,
            s.starts_at, s.ends_at, s.reason, s.decided_at, s.impressions, s.clicks, s.created_at""";

    @Transactional(readOnly = true)
    public Settings settings() {
        return jdbc.sql("select enabled, daily_rate, vat_rate_bps, max_slots, updated_by, updated_at from sponsorship_settings where id = 1")
                .query(Settings.class).single();
    }

    @Transactional
    public Settings updateSettings(boolean enabled, BigDecimal dailyRate, int vatRateBps, int maxSlots, String actor) {
        jdbc.sql("""
                        update sponsorship_settings set enabled = :e, daily_rate = :r, vat_rate_bps = :v, max_slots = :m,
                               updated_by = :by, updated_at = :now where id = 1""")
                .param("e", enabled).param("r", dailyRate).param("v", vatRateBps).param("m", maxSlots).param("by", actor)
                .param("now", Timestamp.from(clock.instant())).update();
        audit.record("SPONSORSHIP_SETTINGS_CHANGED", "SPONSORSHIP_SETTINGS", 1,
                Map.of("enabled", enabled, "dailyRate", dailyRate, "vatRateBps", vatRateBps, "maxSlots", maxSlots));
        return settings();
    }

    /** The store asks; the price is fixed now at the current daily rate. */
    @Transactional
    public Sponsorship request(UUID vendorId, UUID productId, int days, String actor) {
        Settings settings = settings();
        if (!settings.enabled()) {
            throw new BusinessException(CatalogErrorCode.SPONSORSHIP_UNAVAILABLE);
        }
        String vendorName = jdbc.sql("""
                        select vs.display_name from products p join vendor_states vs on vs.vendor_id = p.vendor_id
                        where p.id = :p and p.vendor_id = :v and p.status = 'ACTIVE' and vs.status = 'ACTIVE'""")
                .param("p", productId).param("v", vendorId).query(String.class).optional()
                .orElseThrow(() -> new BusinessException(CatalogErrorCode.SPONSORSHIP_PRODUCT_NOT_LIVE));
        long open = jdbc.sql("""
                        select count(*) from sponsorships where product_id = :p
                        and (status = 'REQUESTED' or status = 'APPROVED' and ends_at > :now)""")
                .param("p", productId).param("now", Timestamp.from(clock.instant())).query(Long.class).single();
        if (open > 0) {
            throw new BusinessException(CatalogErrorCode.SPONSORSHIP_ALREADY_REQUESTED);
        }
        BigDecimal fee = settings.dailyRate().multiply(BigDecimal.valueOf(days)).setScale(2, RoundingMode.HALF_UP);
        BigDecimal vat = vatOn(fee, settings.vatRateBps());
        UUID id = UuidV7.generate();
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                        insert into sponsorships (id, vendor_id, vendor_name, product_id, days, daily_rate, fee, vat, status, requested_by,
                                                  created_at, updated_at)
                        values (:id, :v, :name, :p, :days, :rate, :fee, :vat, 'REQUESTED', :by, :now, :now)""")
                .param("id", id).param("v", vendorId).param("name", vendorName).param("p", productId).param("days", days)
                .param("rate", settings.dailyRate()).param("fee", fee).param("vat", vat).param("by", actor).param("now", now).update();
        audit.record("SPONSORSHIP_REQUESTED", "SPONSORSHIP", id, Map.of("vendorId", vendorId, "productId", productId, "days", days, "fee", fee));
        return one(id);
    }

    /** The store withdraws a request staff have not decided yet. */
    @Transactional
    public Sponsorship cancel(UUID vendorId, UUID id) {
        int updated = jdbc.sql("""
                        update sponsorships set status = 'CANCELLED', updated_at = :now where id = :id and vendor_id = :v and status = 'REQUESTED'""")
                .param("now", Timestamp.from(clock.instant())).param("id", id).param("v", vendorId).update();
        if (updated == 0) {
            throw new BusinessException(CatalogErrorCode.SPONSORSHIP_NOT_PENDING);
        }
        audit.record("SPONSORSHIP_CANCELLED", "SPONSORSHIP", id, Map.of("vendorId", vendorId));
        return one(id);
    }

    /** Staff approve (runs from now for the days asked; fee charged) or reject with a reason. */
    @Transactional
    public Sponsorship decide(UUID id, boolean approve, String reason, String actor) {
        Instant now = clock.instant();
        Sponsorship s = one(id);
        Instant ends = now.plus(Duration.ofDays(s.days()));
        int updated = jdbc.sql("""
                        update sponsorships set status = :st, reason = :r, decided_by = :by, decided_at = :now, updated_at = :now,
                               starts_at = :start, ends_at = :end
                        where id = :id and status = 'REQUESTED'""")
                .param("st", approve ? "APPROVED" : "REJECTED").param("r", reason).param("by", actor).param("now", Timestamp.from(now))
                .param("start", approve ? Timestamp.from(now) : null).param("end", approve ? Timestamp.from(ends) : null)
                .param("id", id).update();
        if (updated == 0) {
            throw new BusinessException(CatalogErrorCode.SPONSORSHIP_NOT_PENDING);
        }
        if (approve) {
            events.sponsorshipApproved(new CatalogEvents.SponsorshipApproved(id, s.vendorId(), s.vendorName(), s.productId(),
                    s.productTitle(), s.days(), s.fee(), s.vat(), now, ends, now));
        }
        audit.record(approve ? "SPONSORSHIP_APPROVED" : "SPONSORSHIP_REJECTED", "SPONSORSHIP", id,
                Map.of("vendorId", s.vendorId(), "fee", s.fee(), "reason", reason == null ? "" : reason));
        return one(id);
    }

    @Transactional(readOnly = true)
    public CursorPage<Sponsorship> list(UUID vendorId, String status, int page, int size) {
        String where = (vendorId == null ? "true" : "s.vendor_id = :v") + (status == null ? "" : switch (status) {
            case "LIVE" -> " and s.status = 'APPROVED' and s.ends_at > now()";
            case "ENDED" -> " and s.status = 'APPROVED' and s.ends_at <= now()";
            default -> " and s.status = :st";
        });
        List<Sponsorship> rows = jdbc.sql("select " + COLUMNS + " from sponsorships s join products p on p.id = s.product_id where " + where
                        + " order by s.created_at desc, s.id desc limit :n offset :o")
                .param("v", vendorId == null ? UUID.randomUUID() : vendorId).param("st", status == null ? "" : status)
                .param("n", size + 1).param("o", page * size).query(Sponsorship.class).list();
        boolean more = rows.size() > size;
        return new CursorPage<>(more ? rows.subList(0, size) : rows, more ? String.valueOf(page + 1) : null, more);
    }

    /**
     * Running sponsored products for a page, rotating at random among them; within a category (and its
     * sub-categories) when one is given. Each one returned counts an impression.
     */
    @Transactional
    public List<SponsoredCard> slots(UUID categoryId, int wanted) {
        int limit = Math.min(wanted, settings().maxSlots());
        List<Slot> picked = jdbc.sql("""
                        select s.id, s.product_id from sponsorships s join products p on p.id = s.product_id
                        join vendor_states vs on vs.vendor_id = p.vendor_id
                        where s.status = 'APPROVED' and s.starts_at <= :now and s.ends_at > :now and %s
                          and (cast(:cat as uuid) is null or p.category_id in (
                              select c.id from categories c, categories root
                              where root.id = :cat and (c.path = root.path or c.path like root.path || '/%%')))
                        order by random() limit :n""".formatted(Recommendations.AVAILABLE))
                .param("now", Timestamp.from(clock.instant())).param("cat", categoryId).param("n", limit).query(Slot.class).list();
        if (picked.isEmpty()) {
            return List.of();
        }
        jdbc.sql("update sponsorships set impressions = impressions + 1 where id in (:ids)")
                .param("ids", picked.stream().map(Slot::id).toList()).update();
        Map<UUID, ProductCardRow> byProduct = new java.util.HashMap<>();
        cards.inOrder(picked.stream().map(Slot::productId).toList()).forEach(c -> byProduct.put(c.id(), c));
        return picked.stream().filter(s -> byProduct.containsKey(s.productId()))
                .map(s -> new SponsoredCard(s.id(), byProduct.get(s.productId()))).toList();
    }

    /** A shopper opened a sponsored product. Unknown or ended ones are ignored. */
    @Transactional
    public void click(UUID id) {
        jdbc.sql("update sponsorships set clicks = clicks + 1 where id = :id and status = 'APPROVED' and ends_at > :now")
                .param("id", id).param("now", Timestamp.from(clock.instant())).update();
    }

    static BigDecimal vatOn(BigDecimal fee, int bps) {
        return fee.multiply(BigDecimal.valueOf(bps)).divide(BigDecimal.valueOf(10_000), 2, RoundingMode.HALF_UP);
    }

    private Sponsorship one(UUID id) {
        return jdbc.sql("select " + COLUMNS + " from sponsorships s join products p on p.id = s.product_id where s.id = :id")
                .param("id", id).query(Sponsorship.class).optional()
                .orElseThrow(() -> new BusinessException(CatalogErrorCode.SPONSORSHIP_NOT_FOUND));
    }

    record Slot(UUID id, UUID productId) {
    }
}
