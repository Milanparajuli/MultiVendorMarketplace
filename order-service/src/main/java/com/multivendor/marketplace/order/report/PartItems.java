package com.multivendor.marketplace.order.report;

import com.multivendor.marketplace.order.orders.OrderItem;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What customers bought in given store parts, for finance to check a store's payout line by line against the
 * goods: who bought it, each item, its price, the commission rate frozen at checkout and the commission.
 */
@Service
public class PartItems {

    public static final int MAX_PARTS = 200;

    private final JdbcClient jdbc;

    public PartItems(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @param lineTotal        price × quantity (before any coupon share, which the marketplace funds)
     * @param commission       on lineTotal at the rate frozen at checkout, as finance counts it
     * @param returnedQuantity received back from the customer (taken off the store's sales)
     */
    public record Item(String productTitle, String variantName, String sku, int quantity, BigDecimal unitPrice, BigDecimal lineTotal,
                       BigDecimal discountShare, int commissionRateBps, BigDecimal commission, int returnedQuantity) {
    }

    public record Part(UUID vendorOrderId, String orderNumber, String customerOrderNumber, String customerName, String city,
                       String paymentMethod, Instant placedAt, List<Item> items) {
    }

    @Transactional(readOnly = true)
    public List<Part> of(Collection<UUID> vendorOrderIds) {
        if (vendorOrderIds.isEmpty()) {
            return List.of();
        }
        Map<UUID, Part> parts = new LinkedHashMap<>();
        jdbc.sql("""
                        select v.id, v.order_number, c.order_number as customer_order_number, c.ship_recipient, c.ship_city,
                               c.payment_method, c.placed_at,
                               i.product_title, i.variant_name, i.sku, i.quantity, i.unit_price, i.line_total, i.discount_share,
                               i.commission_rate_bps,
                               coalesce((select sum(r.quantity) from return_requests r where r.vendor_order_id = v.id
                                         and r.variant_id = i.variant_id and r.status = 'RECEIVED'), 0) as returned
                        from vendor_orders v join customer_orders c on c.id = v.customer_order_id
                        join order_items i on i.vendor_order_id = v.id
                        where v.id in (:ids)
                        order by c.placed_at, v.order_number, i.product_title, i.variant_name""")
                .param("ids", vendorOrderIds)
                .query((rs, n) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    if (!parts.containsKey(id)) {
                        parts.put(id, new Part(id, rs.getString("order_number"), rs.getString("customer_order_number"),
                                rs.getString("ship_recipient"), rs.getString("ship_city"), rs.getString("payment_method"),
                                rs.getTimestamp("placed_at").toInstant(), new ArrayList<>()));
                    }
                    Part part = parts.get(id);
                    BigDecimal lineTotal = rs.getBigDecimal("line_total");
                    int bps = rs.getInt("commission_rate_bps");
                    part.items().add(new Item(rs.getString("product_title"), rs.getString("variant_name"), rs.getString("sku"), rs.getInt("quantity"),
                            rs.getBigDecimal("unit_price"), lineTotal, rs.getBigDecimal("discount_share"), bps, OrderItem.commission(lineTotal, bps),
                            rs.getInt("returned")));
                    return null;
                }).list();
        return List.copyOf(parts.values());
    }
}
