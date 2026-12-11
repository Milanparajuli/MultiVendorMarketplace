package com.multivendor.marketplace.catalog.discovery;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * What shoppers look at. One row per visitor, product and day (repeat views add to it), so the table grows with
 * distinct visits, not page loads. A signed-in customer is the visitor; a guest is the browser's random id.
 * Feeds recently viewed, "customers also viewed" and trending. Views older than {@link #KEEP_DAYS} are removed.
 */
@Component
public class ProductViews {

    static final int KEEP_DAYS = 120;
    private static final ZoneId NEPAL = ZoneId.of("Asia/Kathmandu");

    private final JdbcClient jdbc;
    private final Clock clock;

    public ProductViews(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** @return false when the product is not in the shop window (nothing recorded) */
    @Transactional
    public boolean record(UUID productId, UUID customerId, String visitorId) {
        String visitor = customerId != null ? customerId.toString() : visitorId;
        if (visitor == null) {
            return false;
        }
        Instant now = clock.instant();
        return jdbc.sql("""
                        insert into product_views (visitor, customer_id, product_id, viewed_on, views, last_viewed_at)
                        select :visitor, :customer, p.id, :day, 1, :now from products p
                        join vendor_states vs on vs.vendor_id = p.vendor_id
                        where p.id = :product and p.status = 'ACTIVE' and vs.status = 'ACTIVE'
                        on conflict (visitor, product_id, viewed_on)
                        do update set views = product_views.views + 1, last_viewed_at = excluded.last_viewed_at""")
                .param("visitor", visitor).param("customer", customerId).param("product", productId)
                .param("day", LocalDate.ofInstant(now, NEPAL)).param("now", Timestamp.from(now))
                .update() > 0;
    }

    /** The customer's recently viewed products, newest first. */
    @Transactional(readOnly = true)
    public List<UUID> recent(UUID customerId, int limit) {
        return jdbc.sql("""
                        select product_id from product_views where customer_id = :c
                        group by product_id order by max(last_viewed_at) desc limit :n""")
                .param("c", customerId).param("n", limit).query(UUID.class).list();
    }

    @Transactional
    public void forget(UUID customerId) {
        jdbc.sql("delete from product_views where customer_id = :c").param("c", customerId).update();
    }

    @Transactional
    public int purgeOld() {
        return jdbc.sql("delete from product_views where viewed_on < :d")
                .param("d", LocalDate.ofInstant(clock.instant(), NEPAL).minusDays(KEEP_DAYS)).update();
    }
}
