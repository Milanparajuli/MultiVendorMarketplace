package com.multivendor.marketplace.shared.persistence.job;

import com.multivendor.marketplace.shared.kernel.tenant.Entitlements;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Runs a {@link TenantJob} for the current marketplace, whoever asked (scheduler-service, the super-admin, the
 * fallback). Whatever the job may not do is skipped with a reason, never thrown: a paused job, a marketplace
 * whose status or plan does not allow it, a run already in progress. One run per marketplace and job at a time,
 * across every instance, through a lease in {@code job_state}; a crashed run's lease simply expires.
 */
public class JobExecutor {

    private static final Logger log = LoggerFactory.getLogger(JobExecutor.class);
    /** Kept after the deadline so a run finishing its last batch is not taken over. */
    private static final Duration LEASE_MARGIN = Duration.ofMinutes(2);

    private final Map<String, TenantJob> jobs;
    private final TenantEntitlements entitlements;
    private final JdbcClient jdbc;
    private final Clock clock;

    private final com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry schemas;

    public JobExecutor(List<TenantJob> jobs, TenantEntitlements entitlements, JdbcClient jdbc, Clock clock,
                       com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry schemas) {
        this.schemas = schemas;
        this.jobs = jobs.stream().collect(Collectors.toUnmodifiableMap(TenantJob::key, Function.identity()));
        this.entitlements = entitlements;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public Optional<TenantJob> job(String key) {
        return Optional.ofNullable(jobs.get(key));
    }

    public java.util.Collection<TenantJob> jobs() {
        return jobs.values();
    }

    /**
     * @param nextExpectedAt when the caller will ask again (scheduler-service's next run); the fallback steps in
     *                       only once this has passed. Null: unknown.
     */
    public JobResult execute(String jobKey, JobRun run, Instant nextExpectedAt) {
        // A run is a visit: its connections to the marketplace's database close when it ends.
        return com.multivendor.marketplace.shared.persistence.tenant.TenantRoutingDataSource.visiting(() -> executeHere(jobKey, run, nextExpectedAt));
    }

    private JobResult executeHere(String jobKey, JobRun run, Instant nextExpectedAt) {
        TenantJob job = jobs.get(jobKey);
        if (job == null) {
            return JobResult.skipped("This service has no job " + jobKey + ".");
        }
        String tenant = TenantContext.requireTenantId().toString();
        if (!schemas.holds(tenant)) {
            // E.g. created before this service existed: the catch-up sets it up shortly.
            return JobResult.skipped("This marketplace is not set up in this service yet; it will be shortly.");
        }
        Instant now = clock.instant();
        ensureRow(tenant, jobKey);
        String paused = jdbc.sql("select paused_reason from job_state where tenant_id = :t and job_key = :k and paused")
                .param("t", tenant).param("k", jobKey).query(String.class).optional().orElse(null);
        if (paused != null) {
            return expect(tenant, jobKey, nextExpectedAt, JobResult.skipped("Paused: " + paused));
        }
        Entitlements e;
        try {
            e = entitlements.current();
        } catch (com.multivendor.marketplace.shared.kernel.error.BusinessException ex) {
            return JobResult.skipped("The marketplace's plan and status could not be loaded; it will be tried again.");
        }
        if (!job.runsWhen().contains(e.status())) {
            return expect(tenant, jobKey, nextExpectedAt, JobResult.skipped("Not run while the marketplace is " + e.status() + "."));
        }
        if (job.requires() != null && !e.has(job.requires())) {
            return expect(tenant, jobKey, nextExpectedAt, JobResult.skipped("Not in the marketplace's plan: " + job.requires() + "."));
        }
        int claimed = jdbc.sql("""
                        update job_state set run_id = :run, locked_until = :until, last_started_at = :now, last_trigger = :trigger
                        where tenant_id = :t and job_key = :k and (locked_until is null or locked_until < :now)""")
                .param("run", run.runId()).param("until", Timestamp.from(run.deadline().plus(LEASE_MARGIN)))
                .param("now", Timestamp.from(now)).param("trigger", run.trigger().name()).param("t", tenant).param("k", jobKey).update();
        if (claimed == 0) {
            return JobResult.skipped("Already running.");
        }
        JobResult result;
        long started = System.nanoTime();
        try {
            result = job.run(run);
        } catch (RuntimeException ex) {
            log.error("Job {} failed for marketplace {} (run {})", jobKey, tenant, run.runId(), ex);
            result = JobResult.failed(ex.getClass().getSimpleName() + (ex.getMessage() == null ? "" : ": " + truncate(ex.getMessage())));
        }
        long millis = (System.nanoTime() - started) / 1_000_000;
        jdbc.sql("""
                        update job_state set locked_until = null, run_id = null, last_finished_at = :now, last_outcome = :o,
                            last_processed = :p, last_note = :note, last_millis = :ms,
                            last_succeeded_at = case when :o = 'SUCCEEDED' then :now else last_succeeded_at end,
                            next_expected_at = coalesce(:next, next_expected_at)
                        where tenant_id = :t and job_key = :k and run_id = :run""")
                .param("now", Timestamp.from(clock.instant())).param("o", result.outcome().name()).param("p", result.processed())
                .param("note", result.note()).param("ms", millis).param("next", nextExpectedAt == null ? null : Timestamp.from(nextExpectedAt))
                .param("t", tenant).param("k", jobKey).param("run", run.runId()).update();
        if (result.processed() > 0 || result.outcome() != JobResult.Outcome.SUCCEEDED) {
            log.info("Job {} for marketplace {}: {} ({} items, {} ms{})", jobKey, tenant, result.outcome(), result.processed(), millis,
                    result.more() ? ", more to do" : "");
        }
        return result;
    }

    /** Records a pause (from scheduler-service), so the fallback respects it too. */
    public void paused(String jobKey, boolean paused, String reason) {
        String tenant = TenantContext.requireTenantId().toString();
        ensureRow(tenant, jobKey);
        jdbc.sql("update job_state set paused = :p, paused_reason = :r where tenant_id = :t and job_key = :k")
                .param("p", paused).param("r", paused ? reason : null).param("t", tenant).param("k", jobKey).update();
    }

    /** Whether the fallback should run it now: scheduler-service is past the time it said it would run it. */
    boolean overdue(String jobKey, Instant startedAt, Duration grace) {
        String tenant = TenantContext.requireTenantId().toString();
        Instant now = clock.instant();
        return jdbc.sql("select next_expected_at, last_started_at from job_state where tenant_id = :t and job_key = :k")
                .param("t", tenant).param("k", jobKey)
                .query((rs, n) -> {
                    Timestamp next = rs.getTimestamp(1);
                    Timestamp last = rs.getTimestamp(2);
                    if (next != null) {
                        return next.toInstant().plus(grace).isBefore(now);
                    }
                    Instant since = last == null ? startedAt : last.toInstant();
                    return since.plus(grace).isBefore(now);
                }).optional().orElse(startedAt.plus(grace).isBefore(now));
    }

    private JobResult expect(String tenant, String jobKey, Instant nextExpectedAt, JobResult result) {
        if (nextExpectedAt != null) {
            jdbc.sql("update job_state set next_expected_at = :n where tenant_id = :t and job_key = :k")
                    .param("n", Timestamp.from(nextExpectedAt)).param("t", tenant).param("k", jobKey).update();
        }
        return result;
    }

    private void ensureRow(String tenant, String jobKey) {
        jdbc.sql("insert into job_state (tenant_id, job_key, paused) values (:t, :k, false) on conflict do nothing")
                .param("t", tenant).param("k", jobKey).update();
    }

    private static String truncate(String s) {
        return s.length() > 300 ? s.substring(0, 300) : s;
    }
}
