package com.multivendor.marketplace.order.cart;

import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.order.OrderErrorCode;
import com.multivendor.marketplace.order.client.CatalogClient;
import com.multivendor.marketplace.order.client.CatalogClient.VariantSnapshot;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The signed-in customer's cart. Prices are re-read at checkout; the price at adding is kept to point out changes. */
@Service
public class CartService {

    public static final int MAX_LINES = 50;
    public static final int MAX_QUANTITY = 100;

    private final JdbcClient jdbc;
    private final CatalogClient catalog;
    private final Clock clock;
    private final TransactionTemplate tx;

    public CartService(JdbcClient jdbc, CatalogClient catalog, Clock clock, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /**
     * The lines of a cart kept in the browser: duplicates combined (up to 100), and a missing price taken as
     * today's, so that only a real change is reported.
     */
    public List<CartLine> guestLines(List<GuestItem> items) {
        java.util.LinkedHashMap<UUID, GuestItem> merged = new java.util.LinkedHashMap<>();
        for (GuestItem i : items) {
            merged.merge(i.variantId(), i, (a, b) -> new GuestItem(a.variantId(), Math.min(a.quantity() + b.quantity(), MAX_QUANTITY),
                    a.priceAtAdd() != null ? a.priceAtAdd() : b.priceAtAdd()));
        }
        if (merged.isEmpty()) {
            return List.of();
        }
        java.util.Map<UUID, BigDecimal> prices = new java.util.HashMap<>();
        InternalResponses.data(catalog.snapshots(merged.keySet())).forEach(s -> prices.put(s.variantId(), s.price()));
        return merged.values().stream().map(i -> new CartLine(i.variantId(), i.quantity(),
                i.priceAtAdd() != null ? i.priceAtAdd() : prices.getOrDefault(i.variantId(), BigDecimal.ZERO))).toList();
    }

    /**
     * After signing in: moves a browser cart into the account's. A line already in the account keeps the larger
     * quantity (so merging twice changes nothing); items no longer on sale, and lines past the 50-line limit, are
     * left out. Returns how many lines were left out.
     */
    public int merge(List<GuestItem> items) {
        UUID customerId = CurrentUser.require().id();
        List<CartLine> lines = guestLines(items);
        if (lines.isEmpty()) {
            return 0;
        }
        java.util.Map<UUID, VariantSnapshot> sellable = new java.util.HashMap<>();
        InternalResponses.data(catalog.snapshots(lines.stream().map(CartLine::variantId).toList())).stream()
                .filter(VariantSnapshot::sellable).forEach(s -> sellable.put(s.variantId(), s));
        Integer skipped = tx.execute(status -> {
            lockCart(customerId);
            int left = 0;
            for (CartLine line : lines) {
                VariantSnapshot s = sellable.get(line.variantId());
                if (s == null) {
                    left++;
                    continue;
                }
                boolean present = jdbc.sql("select count(*) from cart_items where customer_id = :c and variant_id = :v")
                        .param("c", customerId).param("v", line.variantId()).query(Long.class).single() > 0;
                if (!present && count(customerId) >= MAX_LINES) {
                    left++;
                    continue;
                }
                jdbc.sql("""
                                insert into cart_items (customer_id, variant_id, quantity, price_at_add, added_at, updated_at)
                                values (:c, :v, :q, :price, :now, :now)
                                on conflict (customer_id, variant_id) do update set
                                    quantity = greatest(cart_items.quantity, excluded.quantity), updated_at = excluded.updated_at
                                """)
                        .param("c", customerId).param("v", line.variantId()).param("q", line.quantity())
                        .param("price", line.priceAtAdd()).param("now", Timestamp.from(clock.instant()))
                        .update();
            }
            return left;
        });
        return skipped == null ? 0 : skipped;
    }

    public List<CartLine> lines(UUID customerId) {
        return jdbc.sql("""
                        select variant_id, quantity, price_at_add from cart_items where customer_id = :customer
                        order by added_at, variant_id
                        """)
                .param("customer", customerId)
                .query((rs, n) -> new CartLine(rs.getObject("variant_id", UUID.class), rs.getInt("quantity"), rs.getBigDecimal("price_at_add")))
                .list();
    }

    /** Adds units (the quantity is added to what is already there, up to 100). Only items on sale can be added. */
    public void add(UUID variantId, int quantity) {
        UUID customerId = CurrentUser.require().id();
        VariantSnapshot snapshot = snapshot(variantId);
        tx.executeWithoutResult(status -> {
            lockCart(customerId);
            boolean present = jdbc.sql("select count(*) from cart_items where customer_id = :c and variant_id = :v")
                    .param("c", customerId).param("v", variantId).query(Long.class).single() > 0;
            if (!present && count(customerId) >= MAX_LINES) {
                throw new BusinessException(OrderErrorCode.CART_LIMIT_REACHED);
            }
            jdbc.sql("""
                            insert into cart_items (customer_id, variant_id, quantity, price_at_add, added_at, updated_at)
                            values (:c, :v, :q, :price, :now, :now)
                            on conflict (customer_id, variant_id) do update set
                                quantity = least(cart_items.quantity + excluded.quantity, :max),
                                price_at_add = excluded.price_at_add, updated_at = excluded.updated_at
                            """)
                    .param("c", customerId).param("v", variantId).param("q", quantity).param("price", snapshot.price())
                    .param("now", Timestamp.from(clock.instant())).param("max", MAX_QUANTITY)
                    .update();
        });
    }

    /** Sets the quantity of an item already in the cart; the price shown is refreshed. */
    public void setQuantity(UUID variantId, int quantity) {
        UUID customerId = CurrentUser.require().id();
        VariantSnapshot snapshot = snapshot(variantId);
        int updated = jdbc.sql("""
                        update cart_items set quantity = :q, price_at_add = :price, updated_at = :now
                        where customer_id = :c and variant_id = :v
                        """)
                .param("q", quantity).param("price", snapshot.price()).param("now", Timestamp.from(clock.instant()))
                .param("c", customerId).param("v", variantId)
                .update();
        if (updated == 0) {
            throw new BusinessException(OrderErrorCode.CART_ITEM_NOT_FOUND);
        }
    }

    /** Removing an item that is not there is not an error. */
    public void remove(UUID variantId) {
        jdbc.sql("delete from cart_items where customer_id = :c and variant_id = :v")
                .param("c", CurrentUser.require().id()).param("v", variantId).update();
    }

    public void clear() {
        jdbc.sql("delete from cart_items where customer_id = :c").param("c", CurrentUser.require().id()).update();
    }

    /** After an order is placed: removes the lines it contained. Runs inside the order's transaction. */
    public void removeOrdered(UUID customerId, Collection<UUID> variantIds) {
        jdbc.sql("delete from cart_items where customer_id = :c and variant_id in (:ids)")
                .param("c", customerId).param("ids", variantIds).update();
    }

    private VariantSnapshot snapshot(UUID variantId) {
        List<VariantSnapshot> found = InternalResponses.data(catalog.snapshots(Set.of(variantId)));
        if (found.isEmpty() || !found.getFirst().sellable()) {
            throw new BusinessException(OrderErrorCode.PRODUCT_UNAVAILABLE);
        }
        return found.getFirst();
    }

    private long count(UUID customerId) {
        return jdbc.sql("select count(*) from cart_items where customer_id = :c").param("c", customerId).query(Long.class).single();
    }

    /** Serialises changes to one customer's cart, so the 50-line limit holds under concurrent requests. */
    private void lockCart(UUID customerId) {
        jdbc.sql("select pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "cart:" + customerId)
                .query((rs, n) -> 1).single();
    }

    public record CartLine(UUID variantId, int quantity, BigDecimal priceAtAdd) {
    }

    public record GuestItem(UUID variantId, int quantity, BigDecimal priceAtAdd) {
    }
}
