package com.multivendor.marketplace.catalog.customer;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What catalog-service holds about one customer: forgetting it when their account is closed, and everything to
 * download (Nepal Privacy Act 2075). Reviews and questions stay for other shoppers, under "Deleted customer".
 */
@Service
public class CustomerData {

    static final String DELETED_NAME = "Deleted customer";

    private final JdbcClient jdbc;

    public CustomerData(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Idempotent. */
    @Transactional
    public void forget(UUID customerId) {
        for (String table : List.of("wishlist_items", "stock_alerts", "product_views")) {
            jdbc.sql("delete from " + table + " where customer_id = :c").param("c", customerId).update();
        }
        jdbc.sql("update product_reviews set reviewer_name = :n where customer_id = :c").param("n", DELETED_NAME).param("c", customerId).update();
        jdbc.sql("update product_questions set asker_name = :n where customer_id = :c").param("n", DELETED_NAME).param("c", customerId).update();
        jdbc.sql("update purchases set reviewer_name = :n where customer_id = :c").param("n", DELETED_NAME).param("c", customerId).update();
    }

    /** The catalogue part of "download my data". */
    @Transactional(readOnly = true)
    public Map<String, Object> export(UUID customerId) {
        return Map.of(
                "reviews", rows("""
                        select p.title as product, r.rating, r.title, r.body, r.status, r.reply, r.created_at, r.updated_at
                        from product_reviews r join products p on p.id = r.product_id
                        where r.customer_id = :c and r.status <> 'DELETED' order by r.created_at""", customerId),
                "questions", rows("""
                        select p.title as product, q.question, q.answer, q.answered_at, q.created_at
                        from product_questions q join products p on p.id = q.product_id
                        where q.customer_id = :c and q.deleted_at is null order by q.created_at""", customerId),
                "wishlist", rows("""
                        select p.title as product, w.added_at from wishlist_items w join products p on p.id = w.product_id
                        where w.customer_id = :c order by w.added_at""", customerId),
                "stockAlerts", rows("""
                        select p.title as product, a.created_at from stock_alerts a join product_variants v on v.id = a.variant_id
                        join products p on p.id = v.product_id where a.customer_id = :c order by a.created_at""", customerId),
                "recentlyViewed", rows("""
                        select p.title as product, max(w.last_viewed_at) as last_viewed_at from product_views w
                        join products p on p.id = w.product_id where w.customer_id = :c
                        group by p.title order by max(w.last_viewed_at) desc limit 200""", customerId));
    }

    private List<Map<String, Object>> rows(String sql, UUID customerId) {
        return jdbc.sql(sql).param("c", customerId).query().listOfRows();
    }
}
