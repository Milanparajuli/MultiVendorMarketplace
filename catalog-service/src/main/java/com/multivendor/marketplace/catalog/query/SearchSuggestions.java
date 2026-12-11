package com.multivendor.marketplace.catalog.query;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/** Search-as-you-type: products, categories and brands whose names match the words typed so far, typos forgiven. */
@Component
public class SearchSuggestions {

    /** How alike a mistyped word and a name must be (0-1); 0.4 forgives a letter or two in a short word. */
    static final double TYPO_TOLERANCE = 0.4;

    private final JdbcClient jdbc;

    public SearchSuggestions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Suggestions(List<ProductHit> products, List<NamedHit> categories, List<NamedHit> brands) {
    }

    public record ProductHit(UUID id, String slug, String title) {
    }

    public record NamedHit(UUID id, String slug, String name) {
    }

    public Suggestions suggest(String q) {
        String text = SearchText.text(q);
        if (text == null || text.length() < 2) {
            return new Suggestions(List.of(), List.of(), List.of());
        }
        List<ProductHit> products = jdbc.sql("""
                        select p.id, p.slug, p.title from products p join vendor_states vs on vs.vendor_id = p.vendor_id
                        where p.status = 'ACTIVE' and vs.status = 'ACTIVE'
                          and (p.search_document @@ to_tsquery('english', :tsq)
                               or public.word_similarity(:text, lower(p.title)) >= :tolerance)
                        order by (p.search_document @@ to_tsquery('english', :tsq)) desc,
                                 public.word_similarity(:text, lower(p.title)) desc, p.rating_count desc, p.id
                        limit 6""")
                .param("tsq", SearchText.prefixQuery(q)).param("text", text).param("tolerance", TYPO_TOLERANCE)
                .query(ProductHit.class).list();
        return new Suggestions(products, named("categories", "true", text), named("brands", "active", text));
    }

    private List<NamedHit> named(String table, String visible, String text) {
        return jdbc.sql("select id, slug, name from " + table + " where " + visible + """
                         and (lower(name) like :prefix or public.word_similarity(:text, lower(name)) >= :tolerance)
                        order by (lower(name) like :prefix) desc, public.word_similarity(:text, lower(name)) desc, name
                        limit 3""")
                .param("prefix", com.multivendor.marketplace.shared.persistence.SqlLike.contains(text))
                .param("text", text).param("tolerance", TYPO_TOLERANCE).query(NamedHit.class).list();
    }
}
