package com.multivendor.marketplace.catalog.wishlist;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.catalog.query.CatalogRows.ProductCardRow;
import com.multivendor.marketplace.catalog.query.ProductQueryMapper;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** Products the signed-in customer saved for later. Only products in the shop window can be saved or are listed. */
@Service
public class WishlistService {

    public static final int MAX_ITEMS = 200;

    private final JdbcClient jdbc;
    private final ProductQueryMapper queries;
    private final Clock clock;

    public WishlistService(JdbcClient jdbc, ProductQueryMapper queries, Clock clock) {
        this.jdbc = jdbc;
        this.queries = queries;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ProductCardRow> list() {
        return queries.wishlist(CurrentUser.require().id());
    }

    @Transactional(readOnly = true)
    public List<UUID> ids() {
        return jdbc.sql("select product_id from wishlist_items where customer_id = :c order by added_at desc")
                .param("c", CurrentUser.require().id()).query(UUID.class).list();
    }

    /** Saving a product already saved is not an error. */
    @Transactional
    public void add(UUID productId) {
        UUID customerId = CurrentUser.require().id();
        boolean visible = jdbc.sql("""
                        select count(*) from products p join vendor_states vs on vs.vendor_id = p.vendor_id
                        where p.id = :p and p.status = 'ACTIVE' and vs.status = 'ACTIVE'
                        """)
                .param("p", productId).query(Long.class).single() > 0;
        if (!visible) {
            throw new BusinessException(CatalogErrorCode.PRODUCT_NOT_FOUND);
        }
        jdbc.sql("select pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "wishlist:" + customerId).query((rs, n) -> 1).single();
        long count = jdbc.sql("select count(*) from wishlist_items where customer_id = :c").param("c", customerId).query(Long.class).single();
        boolean present = jdbc.sql("select count(*) from wishlist_items where customer_id = :c and product_id = :p")
                .param("c", customerId).param("p", productId).query(Long.class).single() > 0;
        if (!present && count >= MAX_ITEMS) {
            throw new BusinessException(CatalogErrorCode.WISHLIST_FULL);
        }
        jdbc.sql("insert into wishlist_items (customer_id, product_id, added_at) values (:c, :p, :now) on conflict do nothing")
                .param("c", customerId).param("p", productId).param("now", Timestamp.from(clock.instant())).update();
    }

    /** Removing a product that is not saved is not an error. */
    @Transactional
    public void remove(UUID productId) {
        jdbc.sql("delete from wishlist_items where customer_id = :c and product_id = :p")
                .param("c", CurrentUser.require().id()).param("p", productId).update();
    }
}
