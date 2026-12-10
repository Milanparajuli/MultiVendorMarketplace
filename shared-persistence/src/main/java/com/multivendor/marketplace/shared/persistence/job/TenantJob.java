package com.multivendor.marketplace.shared.persistence.job;

import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;

import java.util.EnumSet;
import java.util.Set;

/**
 * Background work a service does for one marketplace at a time (cancelling unpaid orders, releasing expired
 * holds, confirming payments). scheduler-service decides when it runs for each marketplace; the service only
 * says what it does. Declare one as a bean; {@link JobExecutor} runs it.
 *
 * <p>A run must be safe to repeat and to stop at any point: claim rows with {@code SKIP LOCKED}, work in
 * batches, and return {@link JobResult#more} when {@link JobRun#maxItems} or the time ran out with work left.
 */
public interface TenantJob {

    /** {@code <service>.<what>}, e.g. {@code order.payment-deadlines}. Never renamed: schedules refer to it. */
    String key();

    String description();

    /**
     * The marketplace statuses it runs in; otherwise the run is skipped. Work that protects customers' money or
     * stock (payments in flight, expiring holds) should also run while a marketplace is suspended.
     */
    default Set<TenantStatus> runsWhen() {
        return EnumSet.of(TenantStatus.ACTIVE, TenantStatus.OVERDUE);
    }

    /** The plan feature it needs, or null. Without it the run is skipped, not failed. */
    default Feature requires() {
        return null;
    }

    JobResult run(JobRun run);
}
