package com.multivendor.marketplace.communication.campaign;

import com.multivendor.marketplace.communication.CommunicationErrorCode;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.AuthenticatedUser;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Offers and announcements from the marketplace. A live campaign is copied into a person's notification list the
 * next time their app asks for it (apps poll), once per person; customers' offers can also show on the storefront.
 */
@Component
public class Campaigns {

    /** The longest a campaign may run. */
    static final Duration MAX_LENGTH = Duration.ofDays(90);

    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final Clock clock;

    public Campaigns(JdbcClient jdbc, AuditTrail audit, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
    }

    /** What an administrator writes. audience: CUSTOMERS, STORES or EVERYONE; startsAt null = now. */
    public record Draft(String title, String body, String link, String imageUrl, String couponCode, String audience,
                        boolean showOnStorefront, Instant startsAt, Instant endsAt) {
    }

    /** reached: people it was delivered to so far; opened: of those, how many read it. */
    public record Row(UUID id, String title, String body, String link, String imageUrl, String couponCode, String audience,
                      boolean showOnStorefront, Instant startsAt, Instant endsAt, Instant endedAt, String createdBy, Instant createdAt,
                      long reached, long opened) {

        public String status(Instant now) {
            if (endedAt != null || !now.isBefore(endsAt)) {
                return "ENDED";
            }
            return now.isBefore(startsAt) ? "SCHEDULED" : "LIVE";
        }
    }

    /** What the storefront shows. */
    public record Offer(UUID id, String title, String body, String link, String imageUrl, String couponCode, Instant endsAt) {
    }

    public UUID create(Draft d) {
        Instant now = clock.instant();
        Instant starts = d.startsAt() == null || d.startsAt().isBefore(now) ? now : d.startsAt();
        if (!d.endsAt().isAfter(starts) || Duration.between(starts, d.endsAt()).compareTo(MAX_LENGTH) > 0) {
            throw new BusinessException(CommunicationErrorCode.CAMPAIGN_DATES_INVALID);
        }
        if (d.showOnStorefront() && "STORES".equals(d.audience())) {
            throw new BusinessException(CommunicationErrorCode.CAMPAIGN_DATES_INVALID, "Only offers for customers show on the storefront.");
        }
        UUID id = UuidV7.generate();
        jdbc.sql("""
                        insert into campaigns (id, title, body, link, image_url, coupon_code, audience, show_on_storefront, starts_at, ends_at,
                                               created_by, created_at, updated_at)
                        values (:id, :title, :body, :link, :image, :coupon, :audience, :storefront, :starts, :ends, :by, :now, :now)""")
                .param("id", id).param("title", d.title()).param("body", d.body()).param("link", d.link()).param("image", d.imageUrl())
                .param("coupon", d.couponCode()).param("audience", d.audience()).param("storefront", d.showOnStorefront())
                .param("starts", Timestamp.from(starts)).param("ends", Timestamp.from(d.endsAt()))
                .param("by", CurrentUser.require().id().toString()).param("now", Timestamp.from(now)).update();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("title", d.title());
        details.put("audience", d.audience());
        details.put("endsAt", d.endsAt().toString());
        audit.record("CAMPAIGN_CREATED", "CAMPAIGN", id, details);
        return id;
    }

    /** Stops a campaign now: it reaches nobody else and leaves the storefront. Already delivered notifications stay. */
    public void end(UUID id) {
        int changed = jdbc.sql("update campaigns set ended_at = :now, updated_at = :now, version = version + 1 where id = :id and ended_at is null")
                .param("now", Timestamp.from(clock.instant())).param("id", id).update();
        if (changed == 0 && !jdbc.sql("select exists (select 1 from campaigns where id = :id)").param("id", id).query(Boolean.class).single()) {
            throw new BusinessException(CommunicationErrorCode.CAMPAIGN_NOT_FOUND);
        }
        if (changed > 0) {
            audit.record("CAMPAIGN_ENDED", "CAMPAIGN", id, Map.of());
        }
    }

    public List<Row> list(int page, int size) {
        return jdbc.sql("""
                        select c.id, c.title, c.body, c.link, c.image_url, c.coupon_code, c.audience, c.show_on_storefront, c.starts_at, c.ends_at,
                               c.ended_at, c.created_by, c.created_at,
                               (select count(*) from notifications n where n.campaign_id = c.id) as reached,
                               (select count(*) from notifications n where n.campaign_id = c.id and n.read_at is not null) as opened
                        from campaigns c order by c.created_at desc limit :limit offset :offset""")
                .param("limit", size + 1).param("offset", page * size).query(Row.class).list();
    }

    public List<Offer> storefrontOffers() {
        return jdbc.sql("""
                        select id, title, body, link, image_url, coupon_code, ends_at from campaigns
                        where show_on_storefront and ended_at is null and starts_at <= :now and ends_at > :now
                        order by starts_at desc limit 10""")
                .param("now", Timestamp.from(clock.instant())).query(Offer.class).list();
    }

    /** Copies live campaigns meant for this person into their notification list (once each). Call in a transaction. */
    public void deliverTo(AuthenticatedUser user) {
        List<String> audiences = new ArrayList<>(List.of("EVERYONE"));
        if (user.hasRole(Role.CUSTOMER)) {
            audiences.add("CUSTOMERS");
        }
        if (user.hasAnyRole(Role.VENDOR_OWNER, Role.VENDOR_STAFF)) {
            audiences.add("STORES");
        }
        jdbc.sql("""
                        insert into notifications (id, campaign_id, user_id, kind, title, body, link, created_at)
                        select gen_random_uuid(), c.id, :user, 'CAMPAIGN', c.title,
                               c.body || case when c.coupon_code is null then '' else ' Use code ' || c.coupon_code || '.' end, c.link, c.starts_at
                        from campaigns c
                        where c.ended_at is null and c.starts_at <= :now and c.ends_at > :now and c.audience in (:audiences)
                          and not exists (select 1 from notifications n where n.campaign_id = c.id and n.user_id = :user)
                        on conflict do nothing""")
                .param("user", user.id()).param("now", Timestamp.from(clock.instant())).param("audiences", audiences).update();
    }
}
