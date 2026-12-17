package com.multivendor.marketplace.order.checkout;

import com.multivendor.marketplace.order.event.OrderEvents;
import com.multivendor.marketplace.shared.kernel.tenant.Quota;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import com.multivendor.marketplace.shared.persistence.tenant.QuotaCounter;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The plan's limit of orders a day: counts each new order, and announces when the day is nearly or fully used. */
@Component
public class DailyOrderLimit {

    /** {@code limit} and {@code remaining} are null when the plan has no daily limit. */
    public record Today(long used, Long limit, Long remaining) {
    }

    private final QuotaCounter quotas;
    private final TenantEntitlements entitlements;
    private final OrderEvents events;

    public DailyOrderLimit(QuotaCounter quotas, TenantEntitlements entitlements, OrderEvents events) {
        this.quotas = quotas;
        this.entitlements = entitlements;
        this.events = events;
    }

    /** Takes one of today's orders, or refuses with QUOTA_EXCEEDED. Joins the order's transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void claim() {
        long used = quotas.claim(Quota.ORDERS_PER_DAY);
        Long limit = entitlements.current().limit(Quota.ORDERS_PER_DAY);
        // The count rises by one at a time, so each of these is met once a day: at 80% and when none are left.
        if (limit != null && (used == (limit * 4 + 4) / 5 || used == limit)) {
            events.dailyLimit(used, limit);
        }
    }

    @Transactional(readOnly = true)
    public Today today() {
        long used = quotas.used(Quota.ORDERS_PER_DAY);
        Long limit = entitlements.current().limit(Quota.ORDERS_PER_DAY);
        return new Today(used, limit, limit == null ? null : Math.max(0, limit - used));
    }
}
