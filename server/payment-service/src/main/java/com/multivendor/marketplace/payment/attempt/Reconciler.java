package com.multivendor.marketplace.payment.attempt;

import com.multivendor.marketplace.common.data.tenant.TenantSchemas;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The safety net for every payment whose outcome is not yet known: customers who never come back from the
 * provider, callbacks that never arrive, provider outages, ambiguous answers, replaced attempts that may still be
 * paid. For each marketplace, attempts that are due are claimed with {@code SKIP LOCKED} (safe with several
 * instances) and a lease, then checked one by one outside any transaction.
 */
@Component
public class Reconciler {

    private static final Logger log = LoggerFactory.getLogger(Reconciler.class);
    private static final int BATCH = 50;
    /** Long enough for one batch of provider calls; a crashed instance's claims come back after it. */
    private static final Duration LEASE = Duration.ofMinutes(5);

    private final TenantSchemas tenants;
    private final ProviderChecks checks;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;

    public Reconciler(TenantSchemas tenants, ProviderChecks checks, JdbcClient jdbc, Clock clock, PlatformTransactionManager transactionManager) {
        this.tenants = tenants;
        this.checks = checks;
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${mvm.payment.reconcile-every:30s}", initialDelayString = "${mvm.payment.reconcile-every:30s}")
    public void run() {
        tenants.forEachTenant(tenant -> runOnce());
    }

    /** One pass for the current marketplace. */
    public void runOnce() {
        List<UUID> due;
        do {
            due = claim();
            for (UUID id : due) {
                try {
                    checks.check(id, Settlement.Source.RECONCILE);
                } catch (RuntimeException ex) {
                    log.warn("Reconciling payment {} failed; it will be retried after its lease", id, ex);
                }
            }
        } while (due.size() == BATCH);
        Instant now = clock.instant();
        tx.executeWithoutResult(s -> jdbc.sql("delete from idempotency_keys where expires_at < :t").param("t", Timestamp.from(now)).update());
    }

    private List<UUID> claim() {
        Instant now = clock.instant();
        return tx.execute(s -> jdbc.sql("""
                update payment_attempts set next_check_at = :lease
                where id in (select id from payment_attempts where next_check_at <= :now
                             order by next_check_at limit :n for update skip locked)
                returning id""")
                .param("lease", Timestamp.from(now.plus(LEASE))).param("now", Timestamp.from(now)).param("n", BATCH)
                .query(UUID.class).list());
    }
}
