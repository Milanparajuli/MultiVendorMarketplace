package com.multivendor.marketplace.scheduler.job;

import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import com.multivendor.marketplace.scheduler.client.MarketplaceClient;
import com.multivendor.marketplace.scheduler.config.SchedulerProperties.JobDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Keeps the list of marketplaces in step with tenant-service, and gives every marketplace that may run jobs a
 * schedule row for every job (new marketplaces, and new jobs in the catalogue). A marketplace that is set up
 * gets its first runs; one that is closed (TERMINATED) or not set up yet (PROVISIONING) gets none. If
 * tenant-service cannot be reached, nothing changes and jobs carry on with the last known list.
 */
@Component
public class MarketplaceSync {

    private static final Logger log = LoggerFactory.getLogger(MarketplaceSync.class);
    public static final Set<TenantStatus> RUNS_JOBS = EnumSet.of(TenantStatus.ACTIVE, TenantStatus.OVERDUE, TenantStatus.SUSPENDED);

    private final MarketplaceClient marketplaces;
    private final JobCatalogue catalogue;
    private final Timing timing;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;

    public MarketplaceSync(MarketplaceClient marketplaces, JobCatalogue catalogue, Timing timing, JdbcClient jdbc, Clock clock,
                           PlatformTransactionManager transactionManager) {
        this.marketplaces = marketplaces;
        this.catalogue = catalogue;
        this.timing = timing;
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${mvm.scheduler.sync-every:60s}", initialDelayString = "${mvm.scheduler.sync-initial-delay:5s}")
    public void sync() {
        List<MarketplaceClient.Marketplace> list;
        try {
            list = InternalResponses.data(marketplaces.list());
        } catch (RuntimeException ex) {
            log.warn("tenant-service unavailable; keeping the last known marketplaces", ex);
            return;
        }
        for (MarketplaceClient.Marketplace m : list) {
            try {
                apply(m);
            } catch (RuntimeException ex) {
                log.warn("Could not update the schedules of marketplace {}", m.tenantId(), ex);
            }
        }
    }

    /** One marketplace as tenant-service reports it now. */
    public void apply(MarketplaceClient.Marketplace m) {
        Instant now = clock.instant();
        tx.executeWithoutResult(s -> {
            String before = jdbc.sql("select status from marketplaces where tenant_id = :t for update").param("t", m.tenantId())
                    .query(String.class).optional().orElse(null);
            jdbc.sql("""
                            insert into marketplaces (tenant_id, slug, status, synced_at) values (:t, :slug, :status, :now)
                            on conflict (tenant_id) do update set slug = excluded.slug, status = excluded.status, synced_at = excluded.synced_at""")
                    .param("t", m.tenantId()).param("slug", m.slug()).param("status", m.status().name()).param("now", Timestamp.from(now)).update();
            boolean runs = RUNS_JOBS.contains(m.status());
            boolean ran = before != null && RUNS_JOBS.contains(TenantStatus.valueOf(before));
            if (!runs) {
                // Closed or not ready: no more runs. Pauses and overrides are kept for if it comes back.
                jdbc.sql("update tenant_jobs set next_run_at = null where tenant_id = :t").param("t", m.tenantId()).update();
                return;
            }
            for (Map.Entry<String, JobDefinition> job : catalogue.all().entrySet()) {
                Instant first = timing.first(m.tenantId(), job.getKey(), job.getValue().defaultSchedule(), now);
                jdbc.sql("""
                                insert into tenant_jobs (tenant_id, job_key, next_run_at) values (:t, :k, :next)
                                on conflict (tenant_id, job_key) do nothing""")
                        .param("t", m.tenantId()).param("k", job.getKey()).param("next", Timestamp.from(first)).update();
            }
            if (!ran) {
                // Just set up (or reopened): every job that is not paused runs soon.
                jdbc.sql("update tenant_jobs set next_run_at = :now where tenant_id = :t and next_run_at is null and not paused")
                        .param("t", m.tenantId()).param("now", Timestamp.from(now)).update();
                log.info("Marketplace {} ({}) now has scheduled jobs", m.slug(), m.tenantId());
            }
        });
    }
}
