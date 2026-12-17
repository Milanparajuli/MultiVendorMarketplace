package com.multivendor.marketplace.shared.persistence.tenant;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.tenant.Quota;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import com.multivendor.marketplace.shared.kernel.tenant.TenantErrorCode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Optional;

/**
 * Plan limits, counted in the same transaction as the write they limit (table {@code quota_usage} in the
 * tenant's schema). One conditional statement claims a unit, so two concurrent writes can never both take the
 * last one. A rolled-back write gives its unit back with the transaction.
 */
public class QuotaCounter {

    private final JdbcClient jdbc;
    private final TenantEntitlements entitlements;
    private final Clock clock;

    public QuotaCounter(JdbcClient jdbc, TenantEntitlements entitlements, Clock clock) {
        this.jdbc = jdbc;
        this.entitlements = entitlements;
        this.clock = clock;
    }

    /** Takes one unit of {@code quota}, or fails with 422 QUOTA_EXCEEDED. Returns how many are now used. */
    @Transactional(propagation = Propagation.MANDATORY)
    public long claim(Quota quota) {
        Long limit = entitlements.current().limit(quota);
        String period = period(quota);
        if (limit != null && limit <= 0) {
            throw new BusinessException(TenantErrorCode.QUOTA_EXCEEDED, quota.exceeded());
        }
        Optional<Long> used = jdbc.sql("""
                        insert into quota_usage (quota, period, used) values (:quota, :period, 1)
                        on conflict (quota, period) do update set used = quota_usage.used + 1
                        where :unlimited or quota_usage.used < :limit
                        returning used
                        """)
                .param("quota", quota.name()).param("period", period)
                .param("unlimited", limit == null).param("limit", limit == null ? 0 : limit)
                .query(Long.class).optional();
        if (used.isEmpty()) {
            throw new BusinessException(TenantErrorCode.QUOTA_EXCEEDED, quota.exceeded());
        }
        return used.get();
    }

    /** Gives one unit back (the counted thing was removed). Daily and monthly quotas are never given back. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(Quota quota) {
        if (quota.period() == Quota.Period.NONE) {
            jdbc.sql("update quota_usage set used = greatest(used - 1, 0) where quota = :quota and period = 'all'")
                    .param("quota", quota.name()).update();
        }
    }

    public long used(Quota quota) {
        return jdbc.sql("select coalesce(max(used), 0) from quota_usage where quota = :quota and period = :period")
                .param("quota", quota.name()).param("period", period(quota)).query(Long.class).single();
    }

    private String period(Quota quota) {
        return switch (quota.period()) {
            case NONE -> "all";
            case DAY -> java.time.LocalDate.now(clock.withZone(com.multivendor.marketplace.shared.kernel.time.NepalFiscalYear.NEPAL)).toString();
            case MONTH -> YearMonth.now(clock.withZone(ZoneOffset.UTC)).toString();
        };
    }
}
