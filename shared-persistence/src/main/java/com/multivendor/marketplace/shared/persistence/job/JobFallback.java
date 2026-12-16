package com.multivendor.marketplace.shared.persistence.job;

import com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Keeps deadlines enforced if scheduler-service is down: a marketplace's job whose expected run is more than
 * {@code grace} late is run here, with the same rules (pause, plan, status, one at a time). While
 * scheduler-service works this never fires.
 */
public class JobFallback {

    private static final Logger log = LoggerFactory.getLogger(JobFallback.class);

    private final JobExecutor executor;
    private final MarketplaceRegistry tenants;
    private final Clock clock;
    private final Duration grace;
    private final Duration budget;
    private final int maxItems;
    private final Instant startedAt;

    public JobFallback(JobExecutor executor, MarketplaceRegistry tenants, Clock clock, Duration grace, Duration budget, int maxItems) {
        this.executor = executor;
        this.tenants = tenants;
        this.clock = clock;
        this.grace = grace;
        this.budget = budget;
        this.maxItems = maxItems;
        this.startedAt = clock.instant();
    }

    @Scheduled(fixedDelayString = "${mvm.jobs.fallback-check:PT1M}", initialDelayString = "${mvm.jobs.fallback-check:PT1M}")
    public void check() {
        tenants.forEachTenant(tenant -> {
            for (TenantJob job : executor.jobs()) {
                if (executor.overdue(job.key(), startedAt, grace)) {
                    log.warn("scheduler-service has not run {} for marketplace {}; running it here", job.key(), tenant);
                    executor.execute(job.key(), new JobRun(UuidV7.generate(), JobRun.Trigger.FALLBACK, clock.instant().plus(budget), maxItems), null);
                }
            }
        });
    }
}
