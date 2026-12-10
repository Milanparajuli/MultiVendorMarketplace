package com.multivendor.marketplace.payment.idempotency;

import com.multivendor.marketplace.shared.persistence.job.JobResult;
import com.multivendor.marketplace.shared.persistence.job.JobRun;
import com.multivendor.marketplace.shared.persistence.job.TenantJob;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.EnumSet;
import java.util.Set;

/** payment.idempotency-cleanup: forgets Idempotency-Keys older than 24 hours, a batch at a time. */
@Component
public class IdempotencyCleanup implements TenantJob {

    private static final int BATCH = 1000;

    private final JdbcClient jdbc;
    private final Clock clock;

    public IdempotencyCleanup(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public String key() {
        return "payment.idempotency-cleanup";
    }

    @Override
    public String description() {
        return "Deletes Idempotency-Keys past their 24 hours.";
    }

    @Override
    public Set<TenantStatus> runsWhen() {
        return EnumSet.of(TenantStatus.ACTIVE, TenantStatus.OVERDUE, TenantStatus.SUSPENDED);
    }

    @Override
    public JobResult run(JobRun run) {
        int total = 0;
        int n;
        do {
            n = jdbc.sql("""
                    delete from idempotency_keys where ctid in
                        (select ctid from idempotency_keys where expires_at < :t limit :n)""")
                    .param("t", Timestamp.from(clock.instant())).param("n", BATCH).update();
            total += n;
        } while (n == BATCH && total < run.maxItems() && run.hasTime(clock));
        return JobResult.done(total, n == BATCH);
    }
}
