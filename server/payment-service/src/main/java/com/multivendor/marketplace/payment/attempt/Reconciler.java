package com.multivendor.marketplace.payment.attempt;

import com.multivendor.marketplace.shared.persistence.job.JobResult;
import com.multivendor.marketplace.shared.persistence.job.JobRun;
import com.multivendor.marketplace.shared.persistence.job.TenantJob;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * payment.reconcile, the safety net for every payment whose outcome is not yet known: customers who never come
 * back from the provider, callbacks that never arrive, provider outages, ambiguous answers, replaced attempts
 * that may still be paid. Attempts that are due are claimed with {@code SKIP LOCKED} and a lease (safe with
 * several instances), then checked one by one outside any transaction.
 *
 * <p>It needs no plan feature and also runs while a marketplace is suspended: money already sent by customers
 * must still be confirmed and credited.
 */
@Component
public class Reconciler implements TenantJob {

    private static final Logger log = LoggerFactory.getLogger(Reconciler.class);
    private static final int BATCH = 50;
    /** Long enough for one batch of provider calls; a crashed instance's claims come back after it. */
    private static final Duration LEASE = Duration.ofMinutes(5);

    private final ProviderChecks checks;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;

    public Reconciler(ProviderChecks checks, JdbcClient jdbc, Clock clock, PlatformTransactionManager transactionManager) {
        this.checks = checks;
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Override
    public String key() {
        return "payment.reconcile";
    }

    @Override
    public String description() {
        return "Asks eSewa and Khalti about payments whose outcome is not known yet, and credits late payments.";
    }

    @Override
    public Set<TenantStatus> runsWhen() {
        return EnumSet.of(TenantStatus.ACTIVE, TenantStatus.OVERDUE, TenantStatus.SUSPENDED);
    }

    @Override
    public JobResult run(JobRun run) {
        int done = 0;
        int failed = 0;
        List<UUID> due;
        do {
            due = claim(Math.min(BATCH, run.maxItems() - done));
            for (UUID id : due) {
                try {
                    checks.check(id, Settlement.Source.RECONCILE);
                } catch (RuntimeException ex) {
                    failed++;
                    log.warn("Reconciling payment {} failed; it will be retried after its lease", id, ex);
                }
                done++;
            }
        } while (due.size() == BATCH && done < run.maxItems() && run.hasTime(clock));
        JobResult result = JobResult.done(done, due.size() == BATCH);
        return failed == 0 ? result : new JobResult(result.outcome(), done, result.more(), failed + " payment(s) could not be checked; retried later.");
    }

    /** Every due payment of the current marketplace, without limits (tests). */
    public void runOnce() {
        run(new JobRun(UUID.randomUUID(), JobRun.Trigger.MANUAL, clock.instant().plus(Duration.ofMinutes(1)), Integer.MAX_VALUE));
    }

    private List<UUID> claim(int n) {
        if (n <= 0) {
            return List.of();
        }
        Instant now = clock.instant();
        return tx.execute(s -> jdbc.sql("""
                update payment_attempts set next_check_at = :lease
                where id in (select id from payment_attempts where next_check_at <= :now
                             order by next_check_at limit :n for update skip locked)
                returning id""")
                .param("lease", Timestamp.from(now.plus(LEASE))).param("now", Timestamp.from(now)).param("n", n)
                .query(UUID.class).list());
    }
}
