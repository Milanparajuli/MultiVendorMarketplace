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
 * What each store is owed today, for finance to pay by hand. Nothing is paid automatically: money is approved on
 * a settlement (one person prepares, another approves) and each transfer is recorded on the store's statement.
 */
@Service
public class PayoutsDue {

    private final JdbcClient jdbc;
    private final Clock clock;

    public PayoutsDue(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * One store with money outstanding.
     *
     * @param readyToPay         on approved statements, not yet transferred: pay it now (before TDS)
     * @param awaitingApproval   on settlements prepared but not approved yet
     * @param held               on statements held (suspended store, bank account to check)
     * @param readyToSettle      return window over and the customer's money received: goes on the next settlement
     *                           (an estimate: VAT on commission is taken off there)
     * @param awaitingCollection return window over, but the customer's money is not received yet (mostly cash on
     *                           delivery the courier still holds)
     * @param inReturnWindow     delivered, customers may still return it
     * @param due                something can be paid or settled today
     */
    public record StoreDue(UUID vendorId, String vendorName, BigDecimal readyToPay, BigDecimal awaitingApproval, BigDecimal held,
                           BigDecimal readyToSettle, BigDecimal awaitingCollection, BigDecimal inReturnWindow, int unpaidOrders,
                           LocalDate lastPaidOn, boolean due) {
    }

    public record Summary(int storesDue, BigDecimal readyToPay, BigDecimal readyToSettle, List<StoreDue> stores) {
    }

    /** Stores with anything outstanding; those due first, the largest amounts first. */
    @Transactional(readOnly = true)
    public Summary today() {
        List<StoreDue> stores = jdbc.sql("""
                        with e as (
                            select vendor_id, max(vendor_name) as vendor_name,
                                   coalesce(sum(amount) filter (where stage = 'DELIVERED' and hold_until <= :now and paid), 0) as ready_to_settle,
                                   coalesce(sum(amount) filter (where stage = 'DELIVERED' and hold_until <= :now and not paid), 0) as awaiting_collection,
                                   coalesce(sum(amount) filter (where stage = 'DELIVERED' and hold_until > :now), 0) as in_return_window,
                                   count(*) filter (where stage in ('DELIVERED', 'IN_SETTLEMENT')) as unpaid_orders
                            from (select vendor_id, vendor_name, stage, hold_until,
                                         goods - commission - returned_goods + returned_commission as amount,
                                         customer_order_id in (select customer_order_id from paid_orders) as paid
                                  from earnings where stage in ('DELIVERED', 'IN_SETTLEMENT')) x
                            group by vendor_id),
                        a as (select vendor_id, max(vendor_name) as vendor_name, sum(earning) as open_adjustments
                              from adjustments where statement_id is null group by vendor_id),
                        s as (select vendor_id, max(vendor_name) as vendor_name,
                                     coalesce(sum(gross_payable - paid_gross) filter (where status in ('PAYABLE', 'PARTLY_PAID')), 0) as ready_to_pay,
                                     coalesce(sum(gross_payable) filter (where status = 'DRAFT'), 0) as awaiting_approval,
                                     coalesce(sum(gross_payable - paid_gross) filter (where status = 'HELD'), 0) as held
                              from statements where gross_payable > 0 group by vendor_id),
                        p as (select vendor_id, max(paid_on) as last_paid_on from payouts where status = 'PAID' group by vendor_id),
                        v as (select vendor_id from e union select vendor_id from a union select vendor_id from s)
                        select v.vendor_id, coalesce(s.vendor_name, e.vendor_name, a.vendor_name) as vendor_name,
                               coalesce(s.ready_to_pay, 0) as ready_to_pay, coalesce(s.awaiting_approval, 0) as awaiting_approval,
                               coalesce(s.held, 0) as held,
                               greatest(coalesce(e.ready_to_settle, 0) + coalesce(a.open_adjustments, 0), 0) as ready_to_settle,
                               coalesce(e.awaiting_collection, 0) as awaiting_collection, coalesce(e.in_return_window, 0) as in_return_window,
                               coalesce(e.unpaid_orders, 0)::int as unpaid_orders, p.last_paid_on,
                               (coalesce(s.ready_to_pay, 0) > 0
                                or coalesce(e.ready_to_settle, 0) + coalesce(a.open_adjustments, 0) > 0) as due
                        from v left join e on e.vendor_id = v.vendor_id left join a on a.vendor_id = v.vendor_id
                        left join s on s.vendor_id = v.vendor_id left join p on p.vendor_id = v.vendor_id
                        where coalesce(s.ready_to_pay, 0) + coalesce(s.awaiting_approval, 0) + coalesce(s.held, 0) <> 0
                           or coalesce(e.unpaid_orders, 0) > 0 or coalesce(a.open_adjustments, 0) <> 0
                        order by due desc, coalesce(s.ready_to_pay, 0) + greatest(coalesce(e.ready_to_settle, 0) + coalesce(a.open_adjustments, 0), 0) desc,
                                 vendor_name""")
                .param("now", Timestamp.from(clock.instant())).query(StoreDue.class).list();
        List<StoreDue> due = stores.stream().filter(StoreDue::due).toList();
        return new Summary(due.size(), sum(due, StoreDue::readyToPay), sum(due, StoreDue::readyToSettle), stores);
    }

    /**
     * One delivered store part not yet paid to the store.
     *
     * @param state       IN_RETURN_WINDOW, AWAITING_COLLECTION (customer's money not received), READY_TO_SETTLE or
     *                    ON_STATEMENT (on a settlement, see statementNumber)
     * @param orderPaid   the customer's money has reached the marketplace (cash verified, or paid online)
     */
    public record UnpaidOrder(UUID id, String orderNumber, String paymentMethod, BigDecimal goods, BigDecimal commission,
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
                        select e.id, e.order_number, e.payment_method, e.goods, e.commission, e.returned_goods - e.returned_commission as returned,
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
