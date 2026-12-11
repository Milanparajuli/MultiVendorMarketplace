package com.multivendor.marketplace.catalog.review;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.catalog.moderation.ContentScreen;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Product reviews. Only a customer who received the product may review it, once (editing replaces it). Reviews show
 * at once; staff can hide one, which also takes it out of the product's rating. The store may reply publicly.
 */
@Service
public class ReviewService {

    private static final String COLUMNS = """
            r.id, r.product_id, p.slug as product_slug, p.title as product_title, r.rating, r.title, r.body, r.reviewer_name,
            r.status, r.hidden_reason, r.reply, r.replied_at, r.created_at, r.updated_at
            """;
    private static final Pattern CURSOR = Pattern.compile("^[0-9TZ:.\\-]{1,40}\\|[0-9a-f-]{36}$");

    private final JdbcClient jdbc;
    private final ContentScreen screen;
    private final Clock clock;

    public ReviewService(JdbcClient jdbc, ContentScreen screen, Clock clock) {
        this.jdbc = jdbc;
        this.screen = screen;
        this.clock = clock;
    }

    /** From order-service: these products reached this customer, who may now review them. Repeats change nothing. */
    @Transactional
    public void recordPurchase(UUID customerId, List<UUID> productIds, UUID vendorOrderId, String reviewerName, Instant deliveredAt) {
        for (UUID productId : productIds) {
            jdbc.sql("""
                            insert into purchases (customer_id, product_id, vendor_order_id, reviewer_name, delivered_at)
                            values (:c, :p, :vo, :name, :at) on conflict do nothing
                            """)
                    .param("c", customerId).param("p", productId).param("vo", vendorOrderId)
                    .param("name", reviewerName).param("at", Timestamp.from(deliveredAt)).update();
        }
    }

    @Transactional(readOnly = true)
    public Summary summary(UUID productId) {
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (int i = 5; i >= 1; i--) {
            counts.put(i, 0);
        }
        jdbc.sql("select rating, count(*) from product_reviews where product_id = :p and status = 'VISIBLE' group by rating")
                .param("p", productId)
                .query((rs, n) -> Map.entry(rs.getInt(1), rs.getInt(2))).list()
                .forEach(e -> counts.put(e.getKey(), e.getValue()));
        int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        int sum = counts.entrySet().stream().mapToInt(e -> e.getKey() * e.getValue()).sum();
        BigDecimal average = total == 0 ? null : BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP);
        return new Summary(average, total, counts);
    }

    /** Visible reviews of a product, newest first, optionally only one star rating. */
    @Transactional(readOnly = true)
    public CursorPage<ReviewView> forProduct(UUID productId, Integer rating, String cursor, int size) {
        return page("r.product_id = :scope and r.status = 'VISIBLE'" + (rating == null ? "" : " and r.rating = :rating"),
                productId, rating, null, cursor, size);
    }

    /** A store's reviews, hidden ones included (so it knows), newest first. */
    @Transactional(readOnly = true)
    public CursorPage<ReviewView> forVendor(UUID vendorId, Integer rating, String cursor, int size) {
        return page("r.vendor_id = :scope and r.status <> 'DELETED'" + (rating == null ? "" : " and r.rating = :rating"), vendorId, rating, null, cursor, size);
    }

    /** Every review of the marketplace, for moderation. */
    @Transactional(readOnly = true)
    public CursorPage<ReviewView> all(String status, Integer rating, String cursor, int size) {
        String where = "r.status <> 'DELETED'" + (status == null ? "" : " and r.status = :status") + (rating == null ? "" : " and r.rating = :rating");
        return page(where, null, rating, status, cursor, size);
    }

    /** Whether you may review this product, and your review if you wrote one. */
    @Transactional(readOnly = true)
    public Mine mine(UUID productId) {
        UUID customerId = CurrentUser.require().id();
        boolean bought = reviewerName(customerId, productId) != null;
        List<ReviewView> found = jdbc.sql("select " + COLUMNS + " from product_reviews r join products p on p.id = r.product_id"
                        + " where r.product_id = :p and r.customer_id = :c and r.status <> 'DELETED'")
                .param("p", productId).param("c", customerId).query(ReviewView.class).list();
        return new Mine(bought, found.isEmpty() ? null : found.getFirst());
    }

    /** Write or replace your review. A review staff hid stays hidden after editing. */
    @Transactional
    public ReviewView write(UUID productId, int rating, String title, String body) {
        UUID customerId = CurrentUser.require().id();
        String name = reviewerName(customerId, productId);
        if (name == null) {
            throw new BusinessException(CatalogErrorCode.REVIEW_NOT_ALLOWED);
        }
        UUID vendorId = jdbc.sql("select vendor_id from products where id = :p").param("p", productId).query(UUID.class).optional()
                .orElseThrow(() -> new BusinessException(CatalogErrorCode.PRODUCT_NOT_FOUND));
        Map<String, String> text = new LinkedHashMap<>();
        text.put("title", title);
        text.put("body", body);
        screen.check(text);
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                        insert into product_reviews (id, product_id, vendor_id, customer_id, reviewer_name, rating, title, body, status,
                                                     created_at, updated_at)
                        values (:id, :p, :v, :c, :name, :rating, :title, :body, 'VISIBLE', :now, :now)
                        on conflict (customer_id, product_id) do update set
                            rating = excluded.rating, title = excluded.title, body = excluded.body, updated_at = excluded.updated_at,
                            -- A review its writer deleted comes back; one staff hid stays hidden.
                            status = case when product_reviews.status = 'DELETED' then 'VISIBLE' else product_reviews.status end,
                            deleted_at = null, reply = case when product_reviews.status = 'DELETED' then null else product_reviews.reply end,
                            replied_at = case when product_reviews.status = 'DELETED' then null else product_reviews.replied_at end
                        """)
                .param("id", com.multivendor.marketplace.shared.persistence.UuidV7.generate()).param("p", productId).param("v", vendorId)
                .param("c", customerId).param("name", name).param("rating", rating).param("title", title).param("body", body)
                .param("now", now).update();
        refreshRating(productId);
        return mine(productId).review();
    }

    @Transactional
    public void deleteMine(UUID productId) {
        // Soft delete: hidden everywhere and out of the rating, kept for the record.
        int removed = jdbc.sql("""
                        update product_reviews set status = 'DELETED', hidden_reason = null, deleted_at = :now
                        where product_id = :p and customer_id = :c and status <> 'DELETED'""")
                .param("p", productId).param("c", CurrentUser.require().id()).param("now", Timestamp.from(clock.instant())).update();
        if (removed > 0) {
            refreshRating(productId);
        }
    }

    /** The store answers a review of its product publicly; null removes the answer. */
    @Transactional
    public ReviewView reply(UUID vendorId, UUID reviewId, String reply) {
        if (reply != null) {
            screen.check(Map.of("text", reply));
        }
        int updated = jdbc.sql("update product_reviews set reply = :reply, replied_at = :at where id = :id and vendor_id = :v and status <> 'DELETED'")
                .param("reply", reply).param("at", reply == null ? null : Timestamp.from(clock.instant()))
                .param("id", reviewId).param("v", vendorId).update();
        if (updated == 0) {
            throw new BusinessException(CatalogErrorCode.REVIEW_NOT_FOUND);
        }
        return one(reviewId);
    }

    /** Staff take a review down (reason required) or put it back; the product's rating follows. */
    @Transactional
    public ReviewView moderate(UUID reviewId, String hideReason) {
        int updated = jdbc.sql("""
                        update product_reviews set status = :status, hidden_reason = :reason, hidden_by = :by
                        where id = :id and status <> 'DELETED'""")
                .param("status", hideReason == null ? "VISIBLE" : "HIDDEN").param("reason", hideReason)
                .param("by", hideReason == null ? null : CurrentUser.require().id()).param("id", reviewId).update();
        if (updated == 0) {
            throw new BusinessException(CatalogErrorCode.REVIEW_NOT_FOUND);
        }
        ReviewView review = one(reviewId);
        refreshRating(review.productId());
        return review;
    }

    private ReviewView one(UUID reviewId) {
        return jdbc.sql("select " + COLUMNS + " from product_reviews r join products p on p.id = r.product_id where r.id = :id")
                .param("id", reviewId).query(ReviewView.class).optional()
                .orElseThrow(() -> new BusinessException(CatalogErrorCode.REVIEW_NOT_FOUND));
    }

    private String reviewerName(UUID customerId, UUID productId) {
        return jdbc.sql("select reviewer_name from purchases where customer_id = :c and product_id = :p order by delivered_at desc limit 1")
                .param("c", customerId).param("p", productId).query(String.class).optional().orElse(null);
    }

    private void refreshRating(UUID productId) {
        jdbc.sql("""
                        update products set
                            rating_count = (select count(*) from product_reviews r where r.product_id = :p and r.status = 'VISIBLE'),
                            rating_sum = (select coalesce(sum(rating), 0) from product_reviews r where r.product_id = :p and r.status = 'VISIBLE')
                        where id = :p
                        """)
                .param("p", productId).update();
    }

    private CursorPage<ReviewView> page(String where, UUID scope, Integer rating, String status, String cursor, int size) {
        String[] after = decode(cursor);
        var spec = jdbc.sql("select " + COLUMNS + " from product_reviews r join products p on p.id = r.product_id where " + where
                        + (after == null ? "" : " and (r.created_at, r.id) < (:afterAt, :afterId)")
                        + " order by r.created_at desc, r.id desc limit :limit")
                .param("limit", size + 1);
        if (scope != null) {
            spec = spec.param("scope", scope);
        }
        if (rating != null) {
            spec = spec.param("rating", rating);
        }
        if (status != null) {
            spec = spec.param("status", status);
        }
        if (after != null) {
            spec = spec.param("afterAt", Timestamp.from(Instant.parse(after[0]))).param("afterId", UUID.fromString(after[1]));
        }
        List<ReviewView> rows = spec.query(ReviewView.class).list();
        boolean more = rows.size() > size;
        List<ReviewView> content = more ? rows.subList(0, size) : rows;
        String next = more ? encode(content.getLast()) : null;
        return new CursorPage<>(content, next, more);
    }

    private static String encode(ReviewView last) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString((last.createdAt() + "|" + last.id()).getBytes(StandardCharsets.UTF_8));
    }

    private static String[] decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            if (!CURSOR.matcher(raw).matches()) {
                throw new IllegalArgumentException();
            }
            String[] parts = raw.split("\\|");
            Instant.parse(parts[0]);
            UUID.fromString(parts[1]);
            return parts;
        } catch (IllegalArgumentException | java.time.format.DateTimeParseException ex) {
            throw BusinessException.invalidField("cursor", "INVALID_CURSOR", "is not a valid cursor");
        }
    }

    /** status and hiddenReason are null in the public list (every review there is visible). */
    public record ReviewView(UUID id, UUID productId, String productSlug, String productTitle, int rating, String title, String body,
                             String reviewerName, String status, String hiddenReason, String reply, Instant repliedAt,
                             Instant createdAt, Instant updatedAt) {

        public ReviewView forPublic() {
            return new ReviewView(id, productId, productSlug, productTitle, rating, title, body, reviewerName, null, null, reply,
                    repliedAt, createdAt, updatedAt);
        }
    }

    /** @param counts number of visible reviews per star rating, 5 down to 1 */
    public record Summary(BigDecimal average, int count, Map<Integer, Integer> counts) {
    }

    public record Mine(boolean canReview, ReviewView review) {
    }

    /** A delivered product the customer has not reviewed yet. */
    public record ToReview(UUID productId, String productSlug, String productTitle, String imageUrl, Instant deliveredAt) {
    }

    /** The signed-in customer's own reviews (hidden ones too, with the reason), newest first. */
    @Transactional(readOnly = true)
    public List<ReviewView> written(UUID customerId) {
        return jdbc.sql("select " + COLUMNS + " from product_reviews r join products p on p.id = r.product_id"
                        + " where r.customer_id = :c and r.status <> 'DELETED' order by r.created_at desc, r.id desc limit 200")
                .param("c", customerId).query(ReviewView.class).list();
    }

    /** Products delivered to the customer, still on sale and not reviewed yet, latest delivery first. */
    @Transactional(readOnly = true)
    public List<ToReview> toReview(UUID customerId) {
        return jdbc.sql("""
                        select p.id as product_id, p.slug as product_slug, p.title as product_title,
                               (select i.url from product_images i where i.product_id = p.id order by i.position limit 1) as image_url,
                               max(b.delivered_at) as delivered_at
                        from purchases b join products p on p.id = b.product_id and p.status = 'ACTIVE'
                        where b.customer_id = :c
                          and not exists (select 1 from product_reviews r where r.product_id = p.id and r.customer_id = :c and r.status <> 'DELETED')
                        group by p.id, p.slug, p.title order by max(b.delivered_at) desc limit 100""")
                .param("c", customerId).query(ToReview.class).list();
    }
}
