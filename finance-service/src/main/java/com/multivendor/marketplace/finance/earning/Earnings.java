package com.multivendor.marketplace.finance.earning;

import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Keeps each store part's earning in step with order-service (guide 10.6). Events arrive in any order and may
 * repeat, so every change is an upsert or a conditional update that a repeat leaves unchanged. Called inside the
 * inbox transaction.
 */
@Component
public class Earnings {

    private final JdbcClient jdbc;
    private final Clock clock;

    public Earnings(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Ordered: shown to the store as pending. A part already delivered or cancelled is left alone. */
    public void placed(UUID vendorOrderId, UUID vendorId, String vendorName, UUID customerOrderId, String orderNumber,
                       BigDecimal goods, BigDecimal commission, Instant placedAt, String paymentMethod) {
        Timestamp now = now();
        // Delivered may have arrived first: then only the payment method is added.
        jdbc.sql("""
                        insert into earnings (id, vendor_id, vendor_name, customer_order_id, order_number, stage, goods, commission, placed_at,
                                              payment_method, created_at, updated_at)
                        values (:id, :vendor, :name, :order, :number, 'PENDING', :goods, :commission, :placed, :method, :now, :now)
                        on conflict (id) do update set payment_method = coalesce(earnings.payment_method, excluded.payment_method)""")
                .param("method", paymentMethod)
                .param("id", vendorOrderId).param("vendor", vendorId).param("name", vendorName).param("order", customerOrderId)
                .param("number", orderNumber).param("goods", goods).param("commission", commission)
                .param("placed", Timestamp.from(placedAt)).param("now", now).update();
    }

    /**
     * Delivered: the exact amounts, on hold until {@code holdUntil} (the last return window). Arriving before
     * "placed" is fine: the row is created here.
     */
    public void delivered(UUID vendorOrderId, UUID vendorId, String vendorName, UUID customerOrderId, String orderNumber,
                          BigDecimal goods, BigDecimal commission, Instant deliveredAt, Instant holdUntil) {
        Timestamp now = now();
        jdbc.sql("""
                        insert into earnings (id, vendor_id, vendor_name, customer_order_id, order_number, stage, goods, commission, placed_at,
                                              delivered_at, hold_until, created_at, updated_at)
                        values (:id, :vendor, :name, :order, :number, 'DELIVERED', :goods, :commission, :delivered, :delivered, :hold, :now, :now)
                        on conflict (id) do update set stage = 'DELIVERED', goods = excluded.goods, commission = excluded.commission,
                            vendor_name = excluded.vendor_name, order_number = excluded.order_number, delivered_at = excluded.delivered_at,
                            hold_until = excluded.hold_until, updated_at = excluded.updated_at, version = earnings.version + 1
                        where earnings.stage in ('PENDING', 'CANCELLED')""")
                .param("id", vendorOrderId).param("vendor", vendorId).param("name", vendorName).param("order", customerOrderId)
                .param("number", orderNumber).param("goods", goods).param("commission", commission)
                .param("delivered", Timestamp.from(deliveredAt)).param("hold", holdUntil == null ? null : Timestamp.from(holdUntil))
                .param("now", now).update();
    }

    /** Rejected or cancelled before delivery: nothing will be earned. A cancellation seen before the order is remembered. */
    public void cancelled(UUID vendorOrderId, UUID vendorId, String vendorName, UUID customerOrderId, String orderNumber) {
        Timestamp now = now();
        jdbc.sql("""
                        insert into earnings (id, vendor_id, vendor_name, customer_order_id, order_number, stage, goods, commission, placed_at,
                                              created_at, updated_at)
                        values (:id, :vendor, :name, :order, :number, 'CANCELLED', 0, 0, :now, :now, :now)
                        on conflict (id) do update set stage = 'CANCELLED', updated_at = excluded.updated_at, version = earnings.version + 1
                        where earnings.stage = 'PENDING'""")
                .param("id", vendorOrderId).param("vendor", vendorId).param("name", vendorName).param("order", customerOrderId)
                .param("number", orderNumber == null ? "?" : orderNumber).param("now", now).update();
    }

    /** The customer's order is paid in full: its delivered parts may be settled once their return windows end. */
    public void paid(UUID customerOrderId, Instant at) {
        jdbc.sql("insert into paid_orders (customer_order_id, paid_at) values (:o, :at) on conflict do nothing")
                .param("o", customerOrderId).param("at", Timestamp.from(at)).update();
    }

    /**
     * Returned units arrived back. Before settlement the earning itself shrinks (the statement shows the net sale);
     * once settled or paid, the store gives it back through an adjustment in its next statement (guide 11.6).
     */
    public void returned(UUID returnId, UUID vendorOrderId, UUID vendorId, String orderNumber, BigDecimal goods, BigDecimal commission) {
        int first = jdbc.sql("insert into applied_returns (return_id, vendor_order_id, applied_at) values (:r, :v, :now) on conflict do nothing")
                .param("r", returnId).param("v", vendorOrderId).param("now", now()).update();
        if (first == 0) {
            return;
        }
        int reduced = jdbc.sql("""
                        update earnings set returned_goods = returned_goods + :goods, returned_commission = returned_commission + :commission,
                            updated_at = :now, version = version + 1
                        where id = :id and stage = 'DELIVERED'""")
                .param("goods", goods).param("commission", commission).param("now", now()).param("id", vendorOrderId).update();
        if (reduced == 1 || (goods.signum() == 0 && commission.signum() == 0)) {
            return;
        }
        String vendorName = jdbc.sql("select vendor_name from earnings where id = :id").param("id", vendorOrderId).query(String.class)
                .optional().orElse(null);
        jdbc.sql("""
                        insert into adjustments (id, vendor_id, vendor_name, kind, earning, commission, source_id, description, created_by, created_at)
                        values (:id, :vendor, :name, 'RETURN', :earning, :commission, :source, :description, 'system', :now)""")
                .param("id", UuidV7.generate()).param("vendor", vendorId).param("name", vendorName)
                .param("earning", goods.subtract(commission).negate()).param("commission", commission.negate())
                .param("source", "return:" + returnId).param("description", "Return on " + orderNumber + " after settlement")
                .param("now", now()).update();
    }

    private Timestamp now() {
        return Timestamp.from(clock.instant());
    }
}
