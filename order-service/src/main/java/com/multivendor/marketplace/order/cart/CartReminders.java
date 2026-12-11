package com.multivendor.marketplace.order.cart;

import com.multivendor.marketplace.order.event.OrderEvents;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import com.multivendor.marketplace.shared.persistence.job.JobResult;
import com.multivendor.marketplace.shared.persistence.job.JobRun;
import com.multivendor.marketplace.shared.persistence.job.TenantJob;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Abandoned-cart reminders (job {@code order.cart-reminders}): a cart last changed between {@code delay} (3 hours)
 * and 7 days ago, whose customer has not placed an order since that change, gets one reminder; the same cart is never
 * reminded twice, and a cart changed later counts as new. communication-service sends it (in-app and email).
 */
@Component
public class CartReminders implements TenantJob {

    static final int BATCH = 100;
    static final Duration MAX_AGE = Duration.ofDays(7);
    private static final Set<TenantStatus> RUNS = EnumSet.of(TenantStatus.ACTIVE, TenantStatus.OVERDUE);

    private final JdbcClient jdbc;
    private final OrderEvents events;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Duration delay;
    private final com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements;

    public CartReminders(JdbcClient jdbc, OrderEvents events, PlatformTransactionManager transactionManager, Clock clock,
                         @Value("${mvm.order.cart-reminder-delay:3h}") Duration delay, com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements) {
        this.entitlements = entitlements;
        this.jdbc = jdbc;
        this.events = events;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.delay = delay;
    }

    @Override
    public String key() {
        return "order.cart-reminders";
    }

    @Override
    public String description() {
        return "Reminds customers of carts left for a few hours (once per cart change).";
    }

    @Override
    public Set<TenantStatus> runsWhen() {
        return RUNS;
    }

    @Override
    public JobResult run(JobRun run) {
        if (!entitlements.has(com.multivendor.marketplace.shared.kernel.tenant.Feature.CART_REMINDERS)) {
            return JobResult.done(0, false);
        }
        int total = 0;
        int n;
        do {
            n = batch();
            total += n;
        } while (n == BATCH && total < run.maxItems() && run.hasTime(clock));
        return JobResult.done(total, n == BATCH);
    }

    record Due(UUID customerId, Instant changedAt, int items, BigDecimal subtotal) {
    }

    /** @return reminders sent */
    public int batch() {
        return Objects.requireNonNull(tx.execute(status -> {
            Instant now = clock.instant();
            List<Due> due = jdbc.sql("""
                            select c.customer_id, max(c.updated_at) as changed_at, sum(c.quantity)::int as items,
                                   sum(c.quantity * c.price_at_add) as subtotal
                            from cart_items c
                            group by c.customer_id
                            having max(c.updated_at) < :readyBefore and max(c.updated_at) > :notBefore
                               and not exists (select 1 from cart_reminders r
                                               where r.customer_id = c.customer_id and r.cart_changed_at >= max(c.updated_at))
                               and not exists (select 1 from customer_orders o
                                               where o.customer_id = c.customer_id and o.placed_at >= max(c.updated_at))
                            order by max(c.updated_at) limit :batch""")
                    .param("readyBefore", Timestamp.from(now.minus(delay))).param("notBefore", Timestamp.from(now.minus(MAX_AGE)))
                    .param("batch", BATCH).query(Due.class).list();
            for (Due d : due) {
                int claimed = jdbc.sql("""
                                insert into cart_reminders (customer_id, cart_changed_at, items, subtotal, sent_at)
                                values (:c, :changed, :items, :subtotal, :now)
                                on conflict (customer_id) do update set cart_changed_at = excluded.cart_changed_at, items = excluded.items,
                                    subtotal = excluded.subtotal, sent_at = excluded.sent_at
                                where cart_reminders.cart_changed_at < excluded.cart_changed_at""")
                        .param("c", d.customerId()).param("changed", Timestamp.from(d.changedAt())).param("items", d.items())
                        .param("subtotal", d.subtotal()).param("now", Timestamp.from(now)).update();
                if (claimed > 0) {
                    events.cartAbandoned(new OrderEvents.CartAbandoned(d.customerId(), d.items(), d.subtotal(), d.changedAt()));
                }
            }
            return due.size();
        }));
    }
}
