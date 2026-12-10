package com.multivendor.marketplace.catalog.discovery;

import com.multivendor.marketplace.catalog.query.CatalogRows.ProductCardRow;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recommendation answers, read from the model {@link RecommendationModel} keeps. Every list holds only products in
 * the shop window and in stock, never the product asked about, and falls back to popular products when the
 * model knows too little (a new marketplace, a new product, a first-time visitor).
 */
@Component
public class Recommendations {

    /** In the shop window and in stock (product p, vendor state vs). */
    public static final String AVAILABLE = """
            p.status = 'ACTIVE' and vs.status = 'ACTIVE' and (case when p.has_variants
                then exists (select 1 from product_variants v where v.product_id = p.id and v.active and v.in_stock)
                else p.in_stock end)""";

    private final JdbcClient jdbc;
    private final ProductCards cards;

    public Recommendations(JdbcClient jdbc, ProductCards cards) {
        this.jdbc = jdbc;
        this.cards = cards;
    }

    /** A recommended product and why: BOUGHT_TOGETHER, VIEWED_TOGETHER, SIMILAR, FOR_YOU, POPULAR. */
    public record Recommended(ProductCardRow product, String reason) {
    }

    /**
     * "Customers also viewed": viewed together, bought together, then the same category and brand; popularity breaks
     * ties.
     */
    @Transactional(readOnly = true)
    public List<Recommended> similar(UUID productId, int limit) {
        List<UUID> ids = jdbc.sql("""
                        with c as (
                            select other_id as id, score as s from product_similarity where product_id = :p and kind = 'VIEWED'
                            union all select other_id, 0.6 * score from product_similarity where product_id = :p and kind = 'BOUGHT'
                            union all select o.id, 0.25 from products me join products o on o.category_id = me.category_id where me.id = :p
                            union all select o.id, 0.1 from products me join products o on o.brand_id = me.brand_id where me.id = :p)
                        select c.id from c join products p on p.id = c.id join vendor_states vs on vs.vendor_id = p.vendor_id
                        left join product_popularity pop on pop.product_id = c.id
                        where c.id <> :p and %s
                        group by c.id order by sum(c.s) + 0.02 * coalesce(max(pop.score), 0) desc limit :n""".formatted(AVAILABLE))
                .param("p", productId).param("n", limit).query(UUID.class).list();
        return label(ids, "SIMILAR");
    }

    /**
     * "Frequently bought together": what the same customers bought. Until there are purchases, popular products of
     * the same top category but another sub-category (a case with a phone, not a second phone).
     */
    @Transactional(readOnly = true)
    public List<Recommended> boughtTogether(UUID productId, int limit) {
        List<UUID> bought = jdbc.sql("""
                        select s.other_id from product_similarity s join products p on p.id = s.other_id
                        join vendor_states vs on vs.vendor_id = p.vendor_id
                        where s.product_id = :p and s.kind = 'BOUGHT' and %s
                        order by s.score desc limit :n""".formatted(AVAILABLE))
                .param("p", productId).param("n", limit).query(UUID.class).list();
        List<Recommended> out = new ArrayList<>(label(bought, "BOUGHT_TOGETHER"));
        if (out.size() < limit) {
            List<UUID> complements = jdbc.sql("""
                            select p.id from products me
                            join categories mc on mc.id = me.category_id
                            join products p on p.id <> me.id and p.category_id <> me.category_id
                            join categories pc on pc.id = p.category_id and split_part(pc.path, '/', 1) = split_part(mc.path, '/', 1)
                            join vendor_states vs on vs.vendor_id = p.vendor_id
                            left join product_popularity pop on pop.product_id = p.id
                            where me.id = :p and %s
                            order by coalesce(pop.score, 0) desc, p.min_price limit :n""".formatted(AVAILABLE))
                    .param("p", productId).param("n", limit).query(UUID.class).list();
            Set<UUID> have = out.stream().map(r -> r.product().id()).collect(Collectors.toSet());
            for (Recommended r : label(complements, "POPULAR")) {
                if (out.size() < limit && have.add(r.product().id())) {
                    out.add(r);
                }
            }
        }
        return out;
    }

    /** Popular now, optionally within a category (and its sub-categories). */
    @Transactional(readOnly = true)
    public List<Recommended> trending(UUID categoryId, int limit) {
        List<UUID> ids = jdbc.sql("""
                        select p.id from products p join vendor_states vs on vs.vendor_id = p.vendor_id
                        left join product_popularity pop on pop.product_id = p.id
                        where %s and (cast(:cat as uuid) is null or p.category_id in (
                            select c.id from categories c, categories root
                            where root.id = :cat and (c.path = root.path or c.path like root.path || '/%%')))
                        order by coalesce(pop.score, 0) desc, p.published_at desc limit :n""".formatted(AVAILABLE))
                .param("cat", categoryId).param("n", limit).query(UUID.class).list();
        return label(ids, "POPULAR");
    }

    /**
     * "Recommended for you". Seeds: the customer's recent views (newer weigh more), purchases and wishlist, plus the
     * products a guest's browser says it saw. Each candidate scores the sum over seeds of seed weight times its
     * similarity (viewed together, bought together 0.8), plus a little for sharing a seed's category, plus
     * popularity. Products already bought are left out, and so are the seeds when there is enough else. The list is
     * then spread out: each further product of a category already shown counts less, at most 4 per category.
     */
    @Transactional(readOnly = true)
    public List<Recommended> forYou(UUID customerId, List<UUID> seen, int limit) {
        Map<UUID, Double> seeds = new LinkedHashMap<>();
        Set<UUID> bought = new LinkedHashSet<>();
        if (customerId != null) {
            List<UUID> recent = jdbc.sql("""
                            select product_id from product_views where customer_id = :c
                            group by product_id order by max(last_viewed_at) desc limit 30""")
                    .param("c", customerId).query(UUID.class).list();
            for (int i = 0; i < recent.size(); i++) {
                seeds.merge(recent.get(i), 1.0 / (1 + 0.15 * i), Double::sum);
            }
            bought.addAll(jdbc.sql("select distinct product_id from purchases where customer_id = :c").param("c", customerId)
                    .query(UUID.class).list());
            bought.forEach(id -> seeds.merge(id, 1.5, Double::sum));
            jdbc.sql("select product_id from wishlist_items where customer_id = :c order by added_at desc limit 30").param("c", customerId)
                    .query(UUID.class).list().forEach(id -> seeds.merge(id, 1.2, Double::sum));
        }
        for (int i = 0; i < Math.min(seen.size(), 30); i++) {
            seeds.merge(seen.get(i), 1.0 / (1 + 0.15 * i), Double::sum);
        }
        if (seeds.isEmpty()) {
            return trending(null, limit);
        }
        List<Scored> scored = jdbc.sql("""
                        with seeds as (select * from unnest(cast(:ids as uuid[]), cast(:weights as float8[])) as s(id, w)),
                        c as (
                            select sim.other_id as id, s.w * sim.score * (case sim.kind when 'BOUGHT' then 0.8 else 1.0 end) as v
                            from seeds s join product_similarity sim on sim.product_id = s.id
                            union all
                            select o.id, 0.15 * s.w from seeds s join products me on me.id = s.id join products o on o.category_id = me.category_id)
                        select c.id, p.category_id as category, sum(c.v) + 0.05 * coalesce(max(pop.score), 0) as score
                        from c join products p on p.id = c.id join vendor_states vs on vs.vendor_id = p.vendor_id
                        left join product_popularity pop on pop.product_id = c.id
                        where %s
                        group by c.id, p.category_id order by score desc limit 200""".formatted(AVAILABLE))
                .param("ids", array(seeds.keySet())).param("weights", array(seeds.values()))
                .query(Scored.class).list();
        List<UUID> picked = diversify(scored, bought, seeds.keySet(), limit);
        List<Recommended> out = new ArrayList<>(label(picked, "FOR_YOU"));
        if (out.size() < limit) {
            Set<UUID> have = new java.util.HashSet<>(picked);
            have.addAll(bought);
            for (Recommended r : trending(null, limit * 2)) {
                if (out.size() < limit && have.add(r.product().id())) {
                    out.add(r);
                }
            }
        }
        return out;
    }

    record Scored(UUID id, UUID category, double score) {
    }

    /** Greedy re-ranking: a product's score is divided by 1 + 0.5 per product of its category already picked. */
    static List<UUID> diversify(List<Scored> scored, Set<UUID> bought, Set<UUID> seeds, int limit) {
        List<Scored> pool = scored.stream().filter(s -> !bought.contains(s.id())).collect(Collectors.toCollection(ArrayList::new));
        long fresh = pool.stream().filter(s -> !seeds.contains(s.id())).count();
        if (fresh >= limit) {
            pool.removeIf(s -> seeds.contains(s.id()));
        }
        Map<UUID, Integer> perCategory = new HashMap<>();
        List<UUID> picked = new ArrayList<>();
        while (picked.size() < limit && !pool.isEmpty()) {
            Scored best = null;
            double bestValue = -1;
            for (Scored s : pool) {
                int shown = perCategory.getOrDefault(s.category(), 0);
                double value = shown >= 4 ? -1 : s.score() / (1 + 0.5 * shown);
                if (value > bestValue) {
                    best = s;
                    bestValue = value;
                }
            }
            if (best == null || bestValue < 0) {
                break;
            }
            pool.remove(best);
            picked.add(best.id());
            perCategory.merge(best.category(), 1, Integer::sum);
        }
        return picked;
    }

    private List<Recommended> label(List<UUID> ids, String reason) {
        return cards.inOrder(ids).stream().map(c -> new Recommended(c, reason)).toList();
    }

    private static String array(Collection<?> values) {
        return values.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
    }
}
