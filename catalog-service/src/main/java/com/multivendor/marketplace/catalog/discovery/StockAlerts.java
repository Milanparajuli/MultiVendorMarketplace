package com.multivendor.marketplace.catalog.discovery;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.catalog.event.CatalogEvents;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Tell me when it is back": a customer asks for a sold-out variant (or simple product); when inventory reports it in
 * stock again, every waiting customer is told once and the request is closed.
 */
@Component
public class StockAlerts {

    static final int MAX_PER_CUSTOMER = 50;

    private final JdbcClient jdbc;
    private final CatalogEvents events;
    private final Clock clock;

    public StockAlerts(JdbcClient jdbc, CatalogEvents events, Clock clock) {
        this.jdbc = jdbc;
        this.events = events;
        this.clock = clock;
    }

    /** @param variantId the variant, or for a simple product the product's own id */
    @Transactional
    public void subscribe(UUID customerId, UUID productId, UUID variantId) {
        Boolean inStock = jdbc.sql("""
                        select case when p.has_variants then v.in_stock else p.in_stock end
                        from products p left join product_variants v on v.product_id = p.id and v.id = :v and v.active
                        where p.id = :p and p.status = 'ACTIVE' and (not p.has_variants and p.id = :v or v.id is not null)""")
                .param("p", productId).param("v", variantId).query(Boolean.class).optional()
                .orElseThrow(() -> new BusinessException(CatalogErrorCode.VARIANT_NOT_FOUND));
        if (inStock) {
            throw new BusinessException(CatalogErrorCode.ALREADY_IN_STOCK);
        }
        long open = jdbc.sql("select count(*) from stock_alerts where customer_id = :c and notified_at is null").param("c", customerId)
                .query(Long.class).single();
        if (open >= MAX_PER_CUSTOMER) {
            throw new BusinessException(CatalogErrorCode.TOO_MANY_STOCK_ALERTS);
        }
        jdbc.sql("""
                        insert into stock_alerts (customer_id, variant_id, product_id, created_at) values (:c, :v, :p, :now)
                        on conflict (customer_id, variant_id) do update set notified_at = null, created_at = excluded.created_at""")
                .param("c", customerId).param("v", variantId).param("p", productId).param("now", Timestamp.from(clock.instant())).update();
    }

    @Transactional
    public void unsubscribe(UUID customerId, UUID variantId) {
        jdbc.sql("delete from stock_alerts where customer_id = :c and variant_id = :v").param("c", customerId).param("v", variantId).update();
    }

    /** The customer's open requests (variant ids). */
    @Transactional(readOnly = true)
    public List<UUID> waiting(UUID customerId, UUID productId) {
        return jdbc.sql("select variant_id from stock_alerts where customer_id = :c and product_id = :p and notified_at is null")
                .param("c", customerId).param("p", productId).query(UUID.class).list();
    }

    /** The variant is back: tell everyone waiting (one event, up to 1000 customers each), in the caller's transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void backInStock(UUID variantId) {
        List<UUID> customers = jdbc.sql("""
                        update stock_alerts set notified_at = :now where variant_id = :v and notified_at is null
                        returning customer_id""")
                .param("v", variantId).param("now", Timestamp.from(clock.instant())).query(UUID.class).list();
        if (customers.isEmpty()) {
            return;
        }
        var product = jdbc.sql("""
                        select p.id, p.slug, p.title, coalesce(v.name, '') as variant from products p
                        left join product_variants v on v.id = :v
                        where p.id = coalesce(v.product_id, :v)""")
                .param("v", variantId).query(CatalogEvents.BackInStockProduct.class).single();
        for (int i = 0; i < customers.size(); i += 1000) {
            events.backInStock(product, variantId, customers.subList(i, Math.min(customers.size(), i + 1000)));
        }
    }
}
