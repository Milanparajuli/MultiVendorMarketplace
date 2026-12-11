package com.multivendor.marketplace.catalog.discovery;

import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import com.multivendor.marketplace.shared.persistence.job.JobResult;
import com.multivendor.marketplace.shared.persistence.job.JobRun;
import com.multivendor.marketplace.shared.persistence.job.TenantJob;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Rebuilds the marketplace's recommendation model (job {@code catalog.recommendations}, every 30 minutes):
 *
 * <ul>
 *   <li><b>Bought together</b> ({@code BOUGHT}): two products are similar when the same customers received both, in
 *       the last year. Score: cosine similarity of their buyer sets, shrunk when few buyers share them
 *       ({@code shared / sqrt(buyersA * buyersB) * shared / (shared + 2)}), so one coincidence does not dominate.</li>
 *   <li><b>Viewed together</b> ({@code VIEWED}): the same, over visits (one visitor on one day) in the last 30 days.</li>
 *   <li><b>Popularity</b>: recent views and purchases, newer counting more (half-lives of about 5 and 21 days),
 *       wishlists, rating and a boost for new arrivals, so new products are not buried before anyone sees them.</li>
 * </ul>
 * Each product keeps its 30 best neighbours of each kind. One customer's or visit's history counts at most its 50
 * (30) latest products, which bounds the work. Everything is replaced in one transaction: readers see the old model
 * or the new one, never half of each.
 */
@Component
public class RecommendationModel implements TenantJob {

    static final int NEIGHBOURS = 30;
    private static final Set<TenantStatus> RUNS = EnumSet.of(TenantStatus.ACTIVE, TenantStatus.OVERDUE);

    private final JdbcClient jdbc;
    private final ProductViews views;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements;

    public RecommendationModel(JdbcClient jdbc, ProductViews views, PlatformTransactionManager transactionManager, Clock clock,
                               com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements) {
        this.entitlements = entitlements;
        this.jdbc = jdbc;
        this.views = views;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Override
    public String key() {
        return "catalog.recommendations";
    }

    @Override
    public String description() {
        return "Rebuilds product recommendations: bought together, viewed together and trending.";
    }

    @Override
    public Set<TenantStatus> runsWhen() {
        return RUNS;
    }

    @Override
    public JobResult run(JobRun run) {
        return entitlements.has(com.multivendor.marketplace.shared.kernel.tenant.Feature.RECOMMENDATIONS) ? JobResult.done(rebuild(), false) : JobResult.done(0, false);
    }

    /** @return how many similarity pairs the model now holds */
    public int rebuild() {
        Timestamp now = Timestamp.from(clock.instant());
        Integer pairs = tx.execute(status -> {
            jdbc.sql("delete from product_similarity").update();
            int bought = jdbc.sql(similarity("BOUGHT", """
                            select customer_id::text as basket, product_id from (
                                select customer_id, product_id, row_number() over (partition by customer_id order by max(delivered_at) desc) as rn
                                from purchases where delivered_at > cast(:now as timestamptz) - interval '365 days'
                                group by customer_id, product_id) x
                            where rn <= 50"""))
                    .param("now", now).param("keep", NEIGHBOURS).update();
            int viewed = jdbc.sql(similarity("VIEWED", """
                            select basket, product_id from (
                                select visitor || '/' || viewed_on as basket, product_id,
                                       row_number() over (partition by visitor, viewed_on order by last_viewed_at desc) as rn
                                from product_views where viewed_on > cast(:now as timestamptz) - interval '30 days') x
                            where rn <= 30"""))
                    .param("now", now).param("keep", NEIGHBOURS).update();
            jdbc.sql("delete from product_popularity").update();
            jdbc.sql("""
                            insert into product_popularity (product_id, score, views_30d, purchases_90d, computed_at)
                            select p.id,
                                   ln(1 + coalesce(v.weighted, 0)) + 2 * ln(1 + coalesce(b.weighted, 0)) + 0.5 * ln(1 + coalesce(w.n, 0))
                                   + case when p.rating_count > 0 then 0.3 * (p.rating_sum::float8 / p.rating_count - 3) else 0 end
                                   + 0.5 * exp(-greatest(extract(epoch from cast(:now as timestamptz) - coalesce(p.published_at, p.created_at)), 0) / 86400 / 14),
                                   coalesce(v.n, 0), coalesce(b.n, 0), :now
                            from products p
                            left join (select product_id, sum(views) as n,
                                              sum(views * exp(-(cast(:now as timestamptz)::date - viewed_on) / 7.0)) as weighted
                                       from product_views where viewed_on > cast(:now as timestamptz) - interval '30 days'
                                       group by product_id) v on v.product_id = p.id
                            left join (select product_id, count(*) as n,
                                              sum(exp(-extract(epoch from cast(:now as timestamptz) - delivered_at) / 86400 / 30)) as weighted
                                       from purchases where delivered_at > cast(:now as timestamptz) - interval '90 days'
                                       group by product_id) b on b.product_id = p.id
                            left join (select product_id, count(*) as n from wishlist_items group by product_id) w on w.product_id = p.id
                            where p.status = 'ACTIVE'""")
                    .param("now", now).update();
            return bought + viewed;
        });
        views.purgeOld();
        return pairs == null ? 0 : pairs;
    }

    /** Cosine similarity over baskets (a customer's purchases, or one visit), shrunk for small overlaps. */
    private static String similarity(String kind, String baskets) {
        return """
                insert into product_similarity (product_id, kind, other_id, score, support)
                with baskets as (%s),
                     sizes as (select product_id, count(distinct basket) as n from baskets group by product_id),
                     pairs as (select a.product_id as p, b.product_id as o, count(distinct a.basket) as shared
                               from baskets a join baskets b on a.basket = b.basket and a.product_id <> b.product_id
                               group by a.product_id, b.product_id),
                     scored as (select pairs.p, pairs.o, pairs.shared,
                                       pairs.shared / sqrt(sp.n::float8 * so.n) * pairs.shared / (pairs.shared + 2.0) as score
                                from pairs join sizes sp on sp.product_id = pairs.p join sizes so on so.product_id = pairs.o),
                     ranked as (select *, row_number() over (partition by p order by score desc, shared desc) as rn from scored)
                select p, '%s', o, score, shared from ranked where rn <= :keep""".formatted(baskets, kind);
    }
}
