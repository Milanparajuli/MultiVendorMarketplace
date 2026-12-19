package com.multivendor.marketplace.order.report;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The back office's questions about orders (guide 15.5, 15.6): what needs someone now, what sold, where orders are
 * stuck, how each store performs, and what looks suspicious. Read-only; dates are Nepal days.
 */
@Component
public class OrderReports {

    public static final ZoneId NEPAL = ZoneId.of("Asia/Kathmandu");

    /** Sales count a store's part unless it was rejected or cancelled; amounts are goods less discount. */
    private static final String SOLD = "v.status not in ('REJECTED', 'CANCELLED')";

    private final JdbcClient jdbc;
    private final Clock clock;

    public OrderReports(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record Overview(long ordersToday, BigDecimal salesToday, BigDecimal salesThisMonth, long awaitingStore, long lateAcceptance,
                           long awaitingDispatch, long failedDeliveries, long unpaidOrders, BigDecimal unpaidAmount, long openReturns,
                           long refundsDue, BigDecimal refundsDueAmount) {
    }

    public Overview overview() {
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, NEPAL);
        Timestamp dayStart = Timestamp.from(today.atStartOfDay(NEPAL).toInstant());
        Timestamp monthStart = Timestamp.from(today.withDayOfMonth(1).atStartOfDay(NEPAL).toInstant());
        return jdbc.sql("""
                        select
                          (select count(*) from customer_orders where placed_at >= :day) as orders_today,
                          (select coalesce(sum(v.goods_subtotal - v.discount_total), 0) from vendor_orders v
                             where v.created_at >= :day and %1$s) as sales_today,
                          (select coalesce(sum(v.goods_subtotal - v.discount_total), 0) from vendor_orders v
                             where v.created_at >= :month and %1$s) as sales_this_month,
                          (select count(*) from vendor_orders where status = 'AWAITING_ACCEPTANCE') as awaiting_store,
                          (select count(*) from vendor_orders v join customer_orders o on o.id = v.customer_order_id where v.status = 'AWAITING_ACCEPTANCE' and v.acceptance_due_at < :now and (o.payment_method = 'CASH_ON_DELIVERY' or o.verified_paid - o.refunded >= o.total_payable)) as late_acceptance,
                          (select count(*) from vendor_orders where status = 'ACCEPTED') as awaiting_dispatch,
                          (select count(*) from vendor_orders where status = 'DELIVERY_FAILED') as failed_deliveries,
                          (select count(*) from customer_orders where status <> 'CANCELLED' and payment_status in ('UNPAID', 'PARTIALLY_PAID')) as unpaid_orders,
                          (select coalesce(sum(total_payable - (verified_paid - refunded)), 0) from customer_orders
                             where status <> 'CANCELLED' and payment_status in ('UNPAID', 'PARTIALLY_PAID')) as unpaid_amount,
                          (select count(*) from return_requests where status in ('REQUESTED', 'APPROVED')) as open_returns,
                          (select count(*) from customer_orders where verified_paid - refunded > total_payable) as refunds_due,
                          (select coalesce(sum(verified_paid - refunded - total_payable), 0) from customer_orders
                             where verified_paid - refunded > total_payable) as refunds_due_amount
                        """.formatted(SOLD))
                .param("day", dayStart).param("month", monthStart).param("now", Timestamp.from(now)).query(Overview.class).single();
    }

    /** by: STORE, CATEGORY, PRODUCT or DAY (Nepal date). key: the id or date; label: a name where the order holds one. */
    public record SalesRow(String key, String label, long orders, long units, BigDecimal gross, BigDecimal discount, BigDecimal net,
                           BigDecimal commission) {
    }

    public List<SalesRow> sales(Instant from, Instant to, String by) {
        String key = switch (by) {
            case "STORE" -> "v.vendor_id::text";
            case "CATEGORY" -> "coalesce(i.category_id::text, 'none')";
            case "PRODUCT" -> "i.product_id::text";
            default -> "to_char(v.created_at at time zone 'Asia/Kathmandu', 'YYYY-MM-DD')";
        };
        String label = switch (by) {
            case "STORE" -> "max(v.vendor_name)";
            case "PRODUCT" -> "max(i.product_title)";
            default -> "null";
        };
        String order = "DAY".equals(by) ? "1" : "6 desc";
        return jdbc.sql("""
                        select %1$s as key, %2$s as label, count(distinct v.id) as orders, sum(i.quantity) as units,
                               sum(i.line_total) as gross, sum(i.discount_share) as discount, sum(i.net_amount) as net,
                               sum(round(i.line_total * i.commission_rate_bps / 10000.0, 2)) as commission
                        from order_items i join vendor_orders v on v.id = i.vendor_order_id
                        where v.created_at >= :from and v.created_at < :to and %3$s
                        group by 1 order by %4$s limit 200""".formatted(key, label, SOLD, order))
                .param("from", Timestamp.from(from)).param("to", Timestamp.from(to)).query(SalesRow.class).list();
    }

    /** How long store parts have sat in each open status, by how long since they last changed. */
    public record AgeingRow(String status, long total, long underADay, long oneToThreeDays, long threeToSevenDays, long overAWeek) {
    }

    public List<AgeingRow> ageing() {
        return jdbc.sql("""
                        select status, count(*) as total,
                               count(*) filter (where updated_at > cast(:now as timestamptz) - interval '1 day') as under_a_day,
                               count(*) filter (where updated_at <= cast(:now as timestamptz) - interval '1 day' and updated_at > cast(:now as timestamptz) - interval '3 days') as one_to_three_days,
                               count(*) filter (where updated_at <= cast(:now as timestamptz) - interval '3 days' and updated_at > cast(:now as timestamptz) - interval '7 days') as three_to_seven_days,
                               count(*) filter (where updated_at <= cast(:now as timestamptz) - interval '7 days') as over_a_week
                        from vendor_orders where status in ('AWAITING_ACCEPTANCE', 'ACCEPTED', 'DISPATCHED', 'DELIVERY_FAILED')
                        group by status order by status""")
                .param("now", Timestamp.from(clock.instant())).query(AgeingRow.class).list();
    }

    /** Rates are per 100 store parts in the range; acceptanceHours is the average time to accept. */
    public record StoreRow(UUID vendorId, String vendorName, long orders, long delivered, long cancelledByStore, long cancelledOther,
                           long failedDeliveries, long returns, BigDecimal cancelRate, BigDecimal returnRate, BigDecimal acceptanceHours,
                           long selfPurchases) {
    }

    public List<StoreRow> storePerformance(Instant from, Instant to) {
        return jdbc.sql("""
                        select v.vendor_id, max(v.vendor_name) as vendor_name, count(*) as orders,
                               count(*) filter (where v.status = 'DELIVERED') as delivered,
                               count(*) filter (where v.status = 'REJECTED' or v.cancelled_by = 'VENDOR') as cancelled_by_store,
                               count(*) filter (where v.status = 'CANCELLED' and v.cancelled_by <> 'VENDOR') as cancelled_other,
                               (select count(*) from delivery_events d join vendor_orders x on x.id = d.vendor_order_id
                                 where x.vendor_id = v.vendor_id and d.outcome = 'FAILED' and d.occurred_at >= :from and d.occurred_at < :to) as failed_deliveries,
                               (select count(*) from return_requests r where r.vendor_id = v.vendor_id and r.requested_at >= :from
                                  and r.requested_at < :to and r.status <> 'CANCELLED') as returns,
                               round(100.0 * count(*) filter (where v.status = 'REJECTED' or v.cancelled_by = 'VENDOR') / count(*), 1) as cancel_rate,
                               round(100.0 * (select count(*) from return_requests r where r.vendor_id = v.vendor_id and r.requested_at >= :from
                                  and r.requested_at < :to and r.status <> 'CANCELLED') / count(*), 1) as return_rate,
                               round(avg(extract(epoch from v.accepted_at - v.created_at) / 3600.0)::numeric, 1) as acceptance_hours,
                               count(*) filter (where v.self_purchase) as self_purchases
                        from vendor_orders v where v.created_at >= :from and v.created_at < :to
                        group by v.vendor_id order by orders desc limit 200""")
                .param("from", Timestamp.from(from)).param("to", Timestamp.from(to)).query(StoreRow.class).list();
    }

    /** Guide 15.3. kind: SELF_PURCHASE (a store's member bought from it), REPEAT_RETURNS (3+ returns), COD_REFUSALS (2+ refused). */
    public record RiskRow(String kind, String subject, String detail, long count, Instant lastAt) {
    }

    public List<RiskRow> risks(Instant from, Instant to) {
        return jdbc.sql("""
                        select 'SELF_PURCHASE' as kind, v.vendor_id::text as subject, max(v.vendor_name) as detail, count(*) as count,
                               max(v.created_at) as last_at
                        from vendor_orders v where v.self_purchase and v.created_at >= :from and v.created_at < :to group by v.vendor_id
                        union all
                        select 'REPEAT_RETURNS', r.customer_id::text, null, count(*), max(r.requested_at)
                        from return_requests r where r.requested_at >= :from and r.requested_at < :to and r.status <> 'CANCELLED'
                        group by r.customer_id having count(*) >= 3
                        union all
                        select 'COD_REFUSALS', o.customer_id::text, null, count(*), max(d.occurred_at)
                        from delivery_events d join vendor_orders v on v.id = d.vendor_order_id join customer_orders o on o.id = v.customer_order_id
                        where d.failure_reason = 'CUSTOMER_REFUSED' and o.payment_method = 'CASH_ON_DELIVERY'
                          and d.occurred_at >= :from and d.occurred_at < :to
                        group by o.customer_id having count(*) >= 2
                        order by 4 desc limit 200""")
                .param("from", Timestamp.from(from)).param("to", Timestamp.from(to)).query(RiskRow.class).list();
    }
}
