package com.multivendor.marketplace.finance.payout;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What each store is owed, for finance to pay by hand on the marketplace's payout days (PayoutSchedule). Nothing is
 * paid automatically: money is approved on a settlement (one person prepares, another approves) and each transfer
 * is recorded on the store's statement.
 */
@Service
public class PayoutsDue {

    private final JdbcClient jdbc;
    private final PayoutSchedule schedules;
    private final Clock clock;

    public PayoutsDue(JdbcClient jdbc, PayoutSchedule schedules, Clock clock) {
        this.jdbc = jdbc;
        this.schedules = schedules;
        this.clock = clock;
    }

    /**
     * One store with money outstanding.
     *
     * @param sales            sold, less returns, on orders ready to pay (return window over, customer's money in),
     *                         including those already on a settlement not yet paid
     * @param commission       what the marketplace earns on those sales
     * @param toPay            what the store gets for them, before TDS (orders not yet on a settlement also before
     *                         VAT on commission, which the settlement takes off)
     * @param approved         part of toPay on approved statements: ready to transfer
     * @param awaitingApproval part of toPay on a settlement prepared but not approved yet
     * @param held             on held statements (suspended store, bank account to check): not in toPay
     * @param awaitingCollection return window over, but the customer's money (mostly cash on delivery the courier
     *                         still holds) has not reached the marketplace: not in toPay
     * @param inReturnWindow   delivered, customers may still return it: not in toPay
     * @param state            DUE_TODAY (today is a payout day), OVERDUE (a payout day passed unpaid), NOT_DUE
     * @param dueSince         the payout day it became due on
     */
    public record StoreDue(UUID vendorId, String vendorName, BigDecimal sales, BigDecimal commission, BigDecimal toPay,
                           BigDecimal approved, BigDecimal awaitingApproval, BigDecimal held, BigDecimal awaitingCollection,
                           BigDecimal inReturnWindow, int unpaidOrders, LocalDate lastPaidOn, String state, LocalDate dueSince) {
        public boolean due() {
            return !"NOT_DUE".equals(state);
        }
    }

    /**
     * @param schedule       the payout days; null until the admin sets them (then nothing is due)
     * @param lastPayoutDay  the latest payout day on or before today
     * @param nextPayoutDay  the next payout day after today
     */
    public record Summary(PayoutSchedule.Schedule schedule, LocalDate today, LocalDate lastPayoutDay, LocalDate nextPayoutDay,
                          int storesDue, BigDecimal toPay, BigDecimal commission, List<StoreDue> stores) {
    }

    private record Row(UUID vendorId, String vendorName, BigDecimal sales, BigDecimal commission, BigDecimal toPay, BigDecimal approved,
                       BigDecimal awaitingApproval, BigDecimal held, BigDecimal awaitingCollection, BigDecimal inReturnWindow,
                       int unpaidOrders, LocalDate lastPaidOn) {
    }

    /** Stores with anything outstanding; those due first, the largest amounts first. */
    @Transactional(readOnly = true)
    public Summary today() {
        LocalDate today = schedules.today();
        PayoutSchedule.Schedule schedule = schedules.current().orElse(null);
        LocalDate lastDay = schedule == null ? null : schedule.lastOnOrBefore(today).orElse(null);
        LocalDate nextDay = schedule == null ? null : schedule.nextAfter(today).orElse(null);
        List<StoreDue> stores = rows().stream().map(r -> {
            boolean owed = r.toPay().signum() > 0 && lastDay != null && (r.lastPaidOn() == null || r.lastPaidOn().isBefore(lastDay));
            String state = !owed ? "NOT_DUE" : lastDay.equals(today) ? "DUE_TODAY" : "OVERDUE";
            return new StoreDue(r.vendorId(), r.vendorName(), r.sales(), r.commission(), r.toPay(), r.approved(), r.awaitingApproval(),
                    r.held(), r.awaitingCollection(), r.inReturnWindow(), r.unpaidOrders(), r.lastPaidOn(), state, owed ? lastDay : null);
        }).sorted(java.util.Comparator.comparing(StoreDue::due).reversed().thenComparing(StoreDue::toPay, java.util.Comparator.reverseOrder()))
                .toList();
        List<StoreDue> due = stores.stream().filter(StoreDue::due).toList();
        return new Summary(schedule, today, lastDay, nextDay, due.size(), sum(due, StoreDue::toPay), sum(due, StoreDue::commission), stores);
    }

    private List<Row> rows() {
        return jdbc.sql("""
                        with x as (
                            select e.vendor_id, e.vendor_name, e.stage, e.hold_until,
                                   e.goods - e.returned_goods as sales, e.commission - e.returned_commission as commission,
                                   e.customer_order_id in (select customer_order_id from paid_orders) as paid
                            from earnings e where e.stage in ('DELIVERED', 'IN_SETTLEMENT')),
                        e as (
                            select vendor_id, max(vendor_name) as vendor_name,
                                   coalesce(sum(sales) filter (where stage = 'DELIVERED' and hold_until <= :now and paid), 0) as sales,
                                   coalesce(sum(commission) filter (where stage = 'DELIVERED' and hold_until <= :now and paid), 0) as commission,
                                   coalesce(sum(sales - commission) filter (where stage = 'DELIVERED' and hold_until <= :now and not paid), 0) as awaiting_collection,
                                   coalesce(sum(sales - commission) filter (where stage = 'DELIVERED' and hold_until > :now), 0) as in_return_window,
                                   count(*) as unpaid_orders
                            from x group by vendor_id),
                        a as (select vendor_id, max(vendor_name) as vendor_name, sum(earning) as adjustments
                              from adjustments where statement_id is null group by vendor_id),
                        s as (select vendor_id, max(vendor_name) as vendor_name,
                                     coalesce(sum(sales) filter (where status in ('DRAFT', 'PAYABLE', 'PARTLY_PAID')), 0) as sales,
                                     coalesce(sum(commission) filter (where status in ('DRAFT', 'PAYABLE', 'PARTLY_PAID')), 0) as commission,
                                     coalesce(sum(gross_payable - paid_gross) filter (where status in ('PAYABLE', 'PARTLY_PAID')), 0) as approved,
                                     coalesce(sum(gross_payable) filter (where status = 'DRAFT'), 0) as awaiting_approval,
                                     coalesce(sum(gross_payable - paid_gross) filter (where status = 'HELD'), 0) as held
                              from statements where gross_payable > 0 group by vendor_id),
                        p as (select vendor_id, max(paid_on) as last_paid_on from payouts where status = 'PAID' group by vendor_id),
                        v as (select vendor_id from e union select vendor_id from a union select vendor_id from s)
                        select v.vendor_id, coalesce(s.vendor_name, e.vendor_name, a.vendor_name) as vendor_name,
                               coalesce(e.sales, 0) + coalesce(s.sales, 0) as sales,
                               coalesce(e.commission, 0) + coalesce(s.commission, 0) as commission,
                               greatest(coalesce(e.sales, 0) - coalesce(e.commission, 0) + coalesce(a.adjustments, 0), 0)
                                   + coalesce(s.approved, 0) + coalesce(s.awaiting_approval, 0) as to_pay,
                               coalesce(s.approved, 0) as approved, coalesce(s.awaiting_approval, 0) as awaiting_approval,
                               coalesce(s.held, 0) as held, coalesce(e.awaiting_collection, 0) as awaiting_collection,
                               coalesce(e.in_return_window, 0) as in_return_window, coalesce(e.unpaid_orders, 0)::int as unpaid_orders,
                               p.last_paid_on
                        from v left join e on e.vendor_id = v.vendor_id left join a on a.vendor_id = v.vendor_id
                        left join s on s.vendor_id = v.vendor_id left join p on p.vendor_id = v.vendor_id
                        where coalesce(s.approved, 0) + coalesce(s.awaiting_approval, 0) + coalesce(s.held, 0) <> 0
                           or coalesce(e.unpaid_orders, 0) > 0 or coalesce(a.adjustments, 0) <> 0
                        order by vendor_name""")
                .param("now", Timestamp.from(clock.instant())).query(Row.class).list();
    }

    /**
     * One delivered store part not yet paid to the store.
     *
     * @param sales       sold, less goods returned; commission likewise; earning = sales − commission
     * @param returned    the goods returned (already off sales)
     * @param state       IN_RETURN_WINDOW, AWAITING_COLLECTION (customer's money not received), READY_TO_SETTLE or
     *                    ON_STATEMENT (on a settlement, see statementNumber)
     * @param orderPaid   the customer's money has reached the marketplace (cash verified, or paid online)
     */
    public record UnpaidOrder(UUID id, String orderNumber, String paymentMethod, BigDecimal sales, BigDecimal commission,
                              BigDecimal returned, BigDecimal earning, Instant placedAt, Instant deliveredAt, Instant holdUntil,
                              boolean orderPaid, String state, String statementNumber) {
    }

    /**
     * @param lastPaidOn  the last transfer to the store; null for a store never paid (then its orders since it began)
     */
    public record StoreOrders(UUID vendorId, String vendorName, LocalDate lastPaidOn, BigDecimal cashOnDelivery, BigDecimal online,
                              BigDecimal total, List<UnpaidOrder> orders) {
    }

    /** A store's delivered orders not yet paid to it (those since its previous payout), oldest delivery first. */
    @Transactional(readOnly = true)
    public StoreOrders orders(UUID vendorId) {
        List<UnpaidOrder> orders = jdbc.sql("""
                        select e.id, e.order_number, e.payment_method, e.goods - e.returned_goods as sales,
                               e.commission - e.returned_commission as commission, e.returned_goods as returned,
                               e.goods - e.commission - e.returned_goods + e.returned_commission as earning,
                               e.placed_at, e.delivered_at, e.hold_until, po.customer_order_id is not null as order_paid,
                               case when e.stage = 'IN_SETTLEMENT' then 'ON_STATEMENT'
                                    when e.hold_until > :now then 'IN_RETURN_WINDOW'
                                    when po.customer_order_id is null then 'AWAITING_COLLECTION'
                                    else 'READY_TO_SETTLE' end as state,
                               st.number as statement_number
                        from earnings e
                        left join paid_orders po on po.customer_order_id = e.customer_order_id
                        left join statements t on t.id = e.statement_id
                        left join settlements st on st.id = t.settlement_id
                        where e.vendor_id = :v and e.stage in ('DELIVERED', 'IN_SETTLEMENT')
                        order by e.delivered_at, e.id
                        limit 1000""")
                .param("v", vendorId).param("now", Timestamp.from(clock.instant())).query(UnpaidOrder.class).list();
        LocalDate lastPaid = jdbc.sql("select max(paid_on) from payouts where vendor_id = :v and status = 'PAID'").param("v", vendorId)
                .query(LocalDate.class).optional().orElse(null);
        String name = jdbc.sql("""
                        select vendor_name from (select vendor_name, updated_at from earnings where vendor_id = :v
                                                 union all select vendor_name, updated_at from statements where vendor_id = :v) n
                        where vendor_name is not null order by updated_at desc limit 1""")
                .param("v", vendorId).query(String.class).optional().orElse(null);
        BigDecimal cod = orders.stream().filter(o -> "CASH_ON_DELIVERY".equals(o.paymentMethod())).map(UnpaidOrder::earning)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
        BigDecimal total = orders.stream().map(UnpaidOrder::earning).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
        return new StoreOrders(vendorId, name, lastPaid, cod, total.subtract(cod), total, orders);
    }

    private static BigDecimal sum(List<StoreDue> rows, java.util.function.Function<StoreDue, BigDecimal> f) {
        return rows.stream().map(f).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
    }
}
