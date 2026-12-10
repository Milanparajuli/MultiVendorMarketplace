package com.multivendor.marketplace.scheduler.job;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.scheduler.SchedulerErrorCode;
import com.multivendor.marketplace.scheduler.config.SchedulerProperties.JobDefinition;
import com.multivendor.marketplace.scheduler.run.Dispatcher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The super-admin's control over when each marketplace's jobs run. Every change is audited with its reason. */
@Service
public class ScheduleAdmin {

    private final JobCatalogue catalogue;
    private final Timing timing;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final Clock clock;

    public ScheduleAdmin(JobCatalogue catalogue, Timing timing, JdbcClient jdbc, AuditTrail audit, Clock clock) {
        this.catalogue = catalogue;
        this.timing = timing;
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
    }

    /** A job across the platform. */
    public record JobSummary(String key, String service, String description, String defaultSchedule, Duration minEvery, Duration timeout,
                             int maxItems, boolean pausedEverywhere, String pauseReason, long marketplacesFailing) {
    }

    /**
     * A job for one marketplace.
     *
     * @param schedule   what it follows now; {@code customSchedule} true when the super-admin changed it
     * @param failing    failed or unreachable {@link Dispatcher#FAILING_AFTER} times in a row or more
     */
    public record MarketplaceJob(String key, String service, String description, String schedule, boolean customSchedule, String scheduleReason,
                                 boolean paused, String pauseReason, Instant pausedUntil, boolean pausedEverywhere, Instant nextRunAt,
                                 boolean running, String lastOutcome, String lastNote, Instant lastFinishedAt, Instant lastSucceededAt,
                                 int consecutiveFailures, boolean failing) {
    }

    @Transactional(readOnly = true)
    public List<JobSummary> jobs() {
        Map<String, String> pauses = new HashMap<>();
        jdbc.sql("select job_key, reason from job_pauses").query((rs, i) -> Map.entry(rs.getString(1), rs.getString(2))).list()
                .forEach(e -> pauses.put(e.getKey(), e.getValue()));
        Map<String, Long> failing = new HashMap<>();
        jdbc.sql("select job_key, count(*) from tenant_jobs where consecutive_failures >= :f group by job_key").param("f", Dispatcher.FAILING_AFTER)
                .query((rs, i) -> Map.entry(rs.getString(1), rs.getLong(2))).list().forEach(e -> failing.put(e.getKey(), e.getValue()));
        return catalogue.all().entrySet().stream().map(e -> {
            JobDefinition d = e.getValue();
            return new JobSummary(e.getKey(), d.service(), d.description(), d.defaultSchedule().describe(), d.minEvery(), d.timeout(), d.maxItems(),
                    pauses.containsKey(e.getKey()), pauses.get(e.getKey()), failing.getOrDefault(e.getKey(), 0L));
        }).toList();
    }

    @Transactional(readOnly = true)
    public List<MarketplaceJob> forMarketplace(UUID tenantId) {
        requireMarketplace(tenantId);
        Instant now = clock.instant();
        return jdbc.sql("""
                        select tj.*, p.job_key is not null as paused_everywhere from tenant_jobs tj
                        left join job_pauses p on p.job_key = tj.job_key
                        where tj.tenant_id = :t order by tj.job_key""")
                .param("t", tenantId)
                .query((rs, i) -> {
                    String key = rs.getString("job_key");
                    if (!catalogue.has(key)) {
                        return null;
                    }
                    JobDefinition d = catalogue.get(key);
                    Integer every = (Integer) rs.getObject("every_seconds");
                    String cron = rs.getString("cron");
                    Timestamp lease = rs.getTimestamp("lease_until");
                    int failures = rs.getInt("consecutive_failures");
                    return new MarketplaceJob(key, d.service(), d.description(), Timing.effective(every, cron, d.defaultSchedule()).describe(),
                            every != null || cron != null, rs.getString("schedule_reason"), rs.getBoolean("paused"), rs.getString("pause_reason"),
                            ts(rs.getTimestamp("paused_until")), rs.getBoolean("paused_everywhere"), ts(rs.getTimestamp("next_run_at")),
                            lease != null && lease.toInstant().isAfter(now), rs.getString("last_outcome"), rs.getString("last_note"),
                            ts(rs.getTimestamp("last_finished_at")), ts(rs.getTimestamp("last_succeeded_at")), failures,
                            failures >= Dispatcher.FAILING_AFTER);
                }).list().stream().filter(java.util.Objects::nonNull).toList();
    }

    public MarketplaceJob one(UUID tenantId, String key) {
        catalogue.get(key);
        return forMarketplace(tenantId).stream().filter(j -> j.key().equals(key)).findFirst()
                .orElseThrow(() -> new BusinessException(SchedulerErrorCode.MARKETPLACE_NOT_SCHEDULED));
    }

    /** A different schedule for this marketplace; from now on (the next run is recalculated). */
    @Transactional
    public MarketplaceJob setSchedule(UUID tenantId, String key, Duration every, String cron, String reason) {
        JobDefinition d = catalogue.get(key);
        lockRow(tenantId, key);
        Schedule schedule;
        try {
            schedule = Schedule.of(every, cron);
        } catch (IllegalArgumentException ex) {
            throw BusinessException.invalidField("every", "Schedule", "give either every (e.g. PT5M) or cron (e.g. 0 30 3 * * *), not both");
        }
        String problem = schedule.problem(d.minEvery());
        if (problem != null) {
            if (problem.startsWith("must not be more frequent")) {
                throw new BusinessException(SchedulerErrorCode.SCHEDULE_TOO_FREQUENT, "This job cannot run more often than every "
                        + d.minEvery().toString().substring(2).toLowerCase() + ".");
            }
            throw BusinessException.invalidField(every != null ? "every" : "cron", "Schedule", problem);
        }
        Instant now = clock.instant();
        jdbc.sql("""
                        update tenant_jobs set every_seconds = :every, cron = :cron, schedule_reason = :reason, schedule_set_by = :by,
                            schedule_set_at = :now, next_run_at = case when paused or next_run_at is null then next_run_at else :next end
                        where tenant_id = :t and job_key = :k""")
                .param("every", every == null ? null : Math.toIntExact(every.toSeconds())).param("cron", schedule.cron()).param("reason", reason)
                .param("by", CurrentUser.actorOrSystem()).param("now", Timestamp.from(now))
                .param("next", Timestamp.from(schedule.next(now, timing.zone(tenantId)))).param("t", tenantId).param("k", key).update();
        audit.record("JOB_SCHEDULE_SET", "TENANT_JOB", tenantId + "/" + key, Map.of("schedule", schedule.describe(), "reason", reason));
        return one(tenantId, key);
    }

    /** Back to the job's default schedule. */
    @Transactional
    public MarketplaceJob clearSchedule(UUID tenantId, String key) {
        JobDefinition d = catalogue.get(key);
        lockRow(tenantId, key);
        Instant now = clock.instant();
        int changed = jdbc.sql("""
                        update tenant_jobs set every_seconds = null, cron = null, schedule_reason = null, schedule_set_by = null, schedule_set_at = null,
                            next_run_at = case when paused or next_run_at is null then next_run_at else :next end
                        where tenant_id = :t and job_key = :k and (every_seconds is not null or cron is not null)""")
                .param("next", Timestamp.from(d.defaultSchedule().next(now, timing.zone(tenantId)))).param("t", tenantId).param("k", key).update();
        if (changed > 0) {
            audit.record("JOB_SCHEDULE_CLEARED", "TENANT_JOB", tenantId + "/" + key, Map.of());
        }
        return one(tenantId, key);
    }

    /** Stops the job for this marketplace, optionally until a time (then it resumes by itself). */
    @Transactional
    public MarketplaceJob pause(UUID tenantId, String key, String reason, Instant until) {
        catalogue.get(key);
        lockRow(tenantId, key);
        Instant now = clock.instant();
        if (until != null && !until.isAfter(now)) {
            throw BusinessException.invalidField("until", "Future", "must be in the future");
        }
        jdbc.sql("""
                        update tenant_jobs set paused = true, pause_reason = :reason, paused_until = cast(:until as timestamptz), paused_by = :by,
                            -- paused: no next run (or the end of the pause, when it has one)
                            next_run_at = case when next_run_at is null then null else cast(:until as timestamptz) end
                        where tenant_id = :t and job_key = :k""")
                .param("reason", reason).param("until", until == null ? null : Timestamp.from(until)).param("by", CurrentUser.actorOrSystem())
                .param("t", tenantId).param("k", key).update();
        audit.record("JOB_PAUSED", "TENANT_JOB", tenantId + "/" + key, Map.of("reason", reason, "until", String.valueOf(until)));
        return one(tenantId, key);
    }

    /** Resumes the job; it runs soon, once, for whatever it missed. */
    @Transactional
    public MarketplaceJob resume(UUID tenantId, String key) {
        catalogue.get(key);
        lockRow(tenantId, key);
        int changed = jdbc.sql("""
                        update tenant_jobs set paused = false, pause_reason = null, paused_until = null, paused_by = null, next_run_at = :now
                        where tenant_id = :t and job_key = :k and paused""")
                .param("now", Timestamp.from(clock.instant())).param("t", tenantId).param("k", key).update();
        if (changed > 0) {
            audit.record("JOB_RESUMED", "TENANT_JOB", tenantId + "/" + key, Map.of());
        }
        return one(tenantId, key);
    }

    /** Runs the job for this marketplace now (after the current run, if one is in progress). */
    @Transactional
    public MarketplaceJob runNow(UUID tenantId, String key) {
        catalogue.get(key);
        Map<String, Object> row = lockRow(tenantId, key);
        boolean everywhere = jdbc.sql("select count(*) from job_pauses where job_key = :k").param("k", key).query(Long.class).single() > 0;
        if (Boolean.TRUE.equals(row.get("paused")) || everywhere) {
            throw new BusinessException(SchedulerErrorCode.JOB_PAUSED);
        }
        String status = jdbc.sql("select status from marketplaces where tenant_id = :t").param("t", tenantId).query(String.class).single();
        if (!MarketplaceSync.RUNS_JOBS.contains(com.multivendor.marketplace.shared.kernel.tenant.TenantStatus.valueOf(status))) {
            throw new BusinessException(SchedulerErrorCode.MARKETPLACE_NOT_SCHEDULED);
        }
        Instant now = clock.instant();
        jdbc.sql("update tenant_jobs set manual_requested_at = :now, next_run_at = :now where tenant_id = :t and job_key = :k")
                .param("now", Timestamp.from(now)).param("t", tenantId).param("k", key).update();
        audit.record("JOB_RUN_REQUESTED", "TENANT_JOB", tenantId + "/" + key, Map.of());
        return one(tenantId, key);
    }

    /** Stops a job for every marketplace (e.g. while its service is repaired). */
    @Transactional
    public void pauseEverywhere(String key, String reason) {
        catalogue.get(key);
        jdbc.sql("""
                        insert into job_pauses (job_key, reason, paused_by, paused_at) values (:k, :r, :by, :now)
                        on conflict (job_key) do update set reason = excluded.reason, paused_by = excluded.paused_by, paused_at = excluded.paused_at""")
                .param("k", key).param("r", reason).param("by", CurrentUser.actorOrSystem()).param("now", Timestamp.from(clock.instant())).update();
        audit.record("JOB_PAUSED_EVERYWHERE", "JOB", key, Map.of("reason", reason));
    }

    @Transactional
    public void resumeEverywhere(String key) {
        catalogue.get(key);
        if (jdbc.sql("delete from job_pauses where job_key = :k").param("k", key).update() > 0) {
            audit.record("JOB_RESUMED_EVERYWHERE", "JOB", key, Map.of());
        }
    }

    private void requireMarketplace(UUID tenantId) {
        if (jdbc.sql("select count(*) from marketplaces where tenant_id = :t").param("t", tenantId).query(Long.class).single() == 0) {
            throw new BusinessException(SchedulerErrorCode.MARKETPLACE_NOT_SCHEDULED);
        }
    }

    private Map<String, Object> lockRow(UUID tenantId, String key) {
        return jdbc.sql("select * from tenant_jobs where tenant_id = :t and job_key = :k for update").param("t", tenantId).param("k", key)
                .query().listOfRows().stream().findFirst().orElseThrow(() -> new BusinessException(SchedulerErrorCode.MARKETPLACE_NOT_SCHEDULED));
    }

    private static Instant ts(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
