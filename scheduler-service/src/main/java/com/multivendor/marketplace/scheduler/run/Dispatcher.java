package com.multivendor.marketplace.scheduler.run;

import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.scheduler.client.ServiceJobsClient;
import com.multivendor.marketplace.scheduler.client.ServiceJobsClient.RunResult;
import com.multivendor.marketplace.scheduler.config.ClientsConfig.JobClients;
import com.multivendor.marketplace.scheduler.config.SchedulerProperties;
import com.multivendor.marketplace.scheduler.config.SchedulerProperties.JobDefinition;
import com.multivendor.marketplace.scheduler.job.JobCatalogue;
import com.multivendor.marketplace.scheduler.job.Schedule;
import com.multivendor.marketplace.scheduler.job.Timing;
import jakarta.annotation.PreDestroy;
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
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Runs each marketplace's due jobs. Every tick it claims due rows ({@code SKIP LOCKED} with a lease, so several
 * instances share the work and a crashed one's claims come back), at most as many per service as that service
 * may have calls in flight, and asks the owning service to run each one.
 *
 * <p>What comes next depends on the answer: done with work left: again in a second; done or skipped: on
 * schedule; failed or unreachable: sooner than the schedule (backoff), never later, and flagged after three
 * failures in a row. A run missed while this service was down runs once, not once per missed slot.
 */
@Component
public class Dispatcher {

    private static final Logger log = LoggerFactory.getLogger(Dispatcher.class);
    public static final int FAILING_AFTER = 3;
    /** Kept after a job's timeout before its claim may be taken again. */
    private static final Duration LEASE_MARGIN = Duration.ofMinutes(1);
    private static final List<Duration> BACKOFF = List.of(Duration.ofSeconds(30), Duration.ofMinutes(1), Duration.ofMinutes(2),
            Duration.ofMinutes(5), Duration.ofMinutes(10), Duration.ofMinutes(30), Duration.ofHours(1));

    private final JobCatalogue catalogue;
    private final JobClients clients;
    private final Timing timing;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final SchedulerProperties properties;
    private final Map<String, Semaphore> slots = new TreeMap<>();
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    public Dispatcher(JobCatalogue catalogue, JobClients clients, Timing timing, JdbcClient jdbc, Clock clock,
                      PlatformTransactionManager transactionManager, SchedulerProperties properties) {
        this.catalogue = catalogue;
        this.clients = clients;
        this.timing = timing;
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.properties = properties;
        properties.services().keySet().forEach(s -> slots.put(s, new Semaphore(properties.perServiceConcurrency())));
    }

    record Claimed(UUID tenantId, String jobKey, boolean manual) {
    }

    @Scheduled(fixedDelayString = "${mvm.scheduler.tick:2s}", initialDelayString = "${mvm.scheduler.tick-initial-delay:10s}")
    public void tick() {
        abandonStale();
        for (Map.Entry<String, Semaphore> service : slots.entrySet()) {
            Semaphore free = service.getValue();
            int n = Math.min(free.availablePermits(), properties.claimBatch());
            if (n == 0) {
                continue;
            }
            for (Claimed c : claim(service.getKey(), n)) {
                if (!free.tryAcquire()) {
                    release(c);
                    continue;
                }
                workers.submit(() -> {
                    try {
                        runOne(c);
                    } finally {
                        free.release();
                    }
                });
            }
        }
    }

    /** Claims and runs everything due now in this thread, then returns (tests). */
    public void runDueNow() {
        abandonStale();
        for (String service : slots.keySet()) {
            List<Claimed> claimed;
            do {
                claimed = claim(service, properties.claimBatch());
                claimed.forEach(this::runOne);
            } while (!claimed.isEmpty());
        }
    }

    private List<Claimed> claim(String service, int n) {
        List<String> keys = catalogue.all().entrySet().stream().filter(e -> e.getValue().service().equals(service)).map(Map.Entry::getKey).toList();
        if (keys.isEmpty()) {
            return List.of();
        }
        Duration longest = keys.stream().map(k -> catalogue.get(k).timeout()).max(Duration::compareTo).orElseThrow();
        Instant now = clock.instant();
        return Objects.requireNonNull(tx.execute(s -> jdbc.sql("""
                        with due as (
                            select tj.tenant_id, tj.job_key, (tj.manual_requested_at is not null) as manual from tenant_jobs tj join marketplaces m on m.tenant_id = tj.tenant_id
                            where tj.job_key in (:keys) and tj.next_run_at <= :now
                              and (tj.lease_until is null or tj.lease_until < :now)
                              and m.status in ('ACTIVE', 'OVERDUE', 'SUSPENDED')
                              and not exists (select 1 from job_pauses p where p.job_key = tj.job_key)
                              and (not tj.paused or (tj.paused_until is not null and tj.paused_until <= :now))
                            order by tj.next_run_at limit :n
                            for update of tj skip locked)
                        update tenant_jobs t set lease_until = :lease,
                            -- only unpaused rows and pauses that have run out are claimed: either way it is not paused now
                            paused = false, pause_reason = null, paused_until = null, paused_by = null,
                            manual_requested_at = null
                        from due where t.tenant_id = due.tenant_id and t.job_key = due.job_key
                        returning t.tenant_id, t.job_key, due.manual""")
                .param("keys", keys).param("now", Timestamp.from(now)).param("n", n)
                .param("lease", Timestamp.from(now.plus(longest).plus(LEASE_MARGIN)))
                .query((rs, i) -> new Claimed(rs.getObject(1, UUID.class), rs.getString(2), rs.getBoolean(3))).list()));
    }

    private void release(Claimed c) {
        jdbc.sql("update tenant_jobs set lease_until = null where tenant_id = :t and job_key = :k")
                .param("t", c.tenantId()).param("k", c.jobKey()).update();
    }

    void runOne(Claimed c) {
        JobDefinition job = catalogue.get(c.jobKey());
        UUID runId = UuidV7.generate();
        Instant started = clock.instant();
        String trigger = c.manual() ? "MANUAL" : "SCHEDULED";
        Row row = tx.execute(s -> {
            jdbc.sql("""
                            insert into job_runs (id, tenant_id, job_key, service, trigger, status, started_at)
                            values (:id, :t, :k, :svc, :trigger, 'RUNNING', :now)""")
                    .param("id", runId).param("t", c.tenantId()).param("k", c.jobKey()).param("svc", job.service())
                    .param("trigger", trigger).param("now", Timestamp.from(started)).update();
            jdbc.sql("update tenant_jobs set last_run_id = :id, last_started_at = :now where tenant_id = :t and job_key = :k")
                    .param("id", runId).param("now", Timestamp.from(started)).param("t", c.tenantId()).param("k", c.jobKey()).update();
            return jdbc.sql("select every_seconds, cron, consecutive_failures from tenant_jobs where tenant_id = :t and job_key = :k")
                    .param("t", c.tenantId()).param("k", c.jobKey())
                    .query((rs, i) -> new Row((Integer) rs.getObject(1), rs.getString(2), rs.getInt(3))).single();
        });
        Schedule schedule = Timing.effective(row.everySeconds(), row.cron(), job.defaultSchedule());
        Instant onSchedule = schedule.next(started, timing.zone(c.tenantId()));

        String status;
        RunResult result = null;
        String note;
        try {
            ServiceJobsClient client = clients.byJob().get(c.jobKey());
            int maxSeconds = (int) Math.max(5, job.timeout().minusSeconds(5).toSeconds());
            result = TenantContext.call(c.tenantId().toString(), () -> com.multivendor.marketplace.shared.kernel.client.InternalResponses.data(
                    client.run(c.jobKey(), new ServiceJobsClient.RunRequest(runId, trigger, maxSeconds, job.maxItems(), onSchedule))));
            status = result.outcome();
            note = result.note();
        } catch (RuntimeException ex) {
            status = "UNREACHABLE";
            note = truncate(job.service() + " did not answer: " + rootMessage(ex));
        }
        finish(c, runId, started, job, status, result, note, onSchedule, row.failures());
    }

    private record Row(Integer everySeconds, String cron, int failures) {
    }

    private void finish(Claimed c, UUID runId, Instant started, JobDefinition job, String status, RunResult result, String note,
                        Instant onSchedule, int failuresBefore) {
        Instant now = clock.instant();
        boolean failed = status.equals("FAILED") || status.equals("UNREACHABLE");
        int failures = failed ? failuresBefore + 1 : 0;
        Instant next;
        if (failed) {
            Instant retry = now.plus(BACKOFF.get(Math.min(failures - 1, BACKOFF.size() - 1)));
            next = retry.isBefore(onSchedule) ? retry : onSchedule;
        } else if (status.equals("SUCCEEDED") && result != null && result.more()) {
            next = now.plusSeconds(1);
        } else {
            next = onSchedule;
        }
        // A missed slot is not made up for: the next run is never in the past.
        if (next.isBefore(now)) {
            next = now;
        }
        Instant nextRun = next;
        long millis = Duration.between(started, now).toMillis();
        tx.executeWithoutResult(s -> {
            jdbc.sql("""
                            update job_runs set status = :st, processed = :p, more = :more, note = :note, finished_at = :now, millis = :ms
                            where id = :id and status = 'RUNNING'""")
                    .param("st", status).param("p", result == null ? null : result.processed())
                    .param("more", result == null ? null : result.more()).param("note", note)
                    .param("now", Timestamp.from(now)).param("ms", millis).param("id", runId).update();
            jdbc.sql("""
                            update tenant_jobs set lease_until = null, consecutive_failures = :f, last_outcome = :st, last_note = :note,
                                last_finished_at = :now, last_succeeded_at = case when :st = 'SUCCEEDED' then :now else last_succeeded_at end,
                                next_run_at = case when paused then paused_until
                                                   when manual_requested_at is not null then :now
                                                   else :next end
                            where tenant_id = :t and job_key = :k and last_run_id = :id""")
                    .param("f", failures).param("st", status).param("note", note).param("now", Timestamp.from(now))
                    .param("next", Timestamp.from(nextRun)).param("t", c.tenantId()).param("k", c.jobKey()).param("id", runId).update();
        });
        if (failures == FAILING_AFTER) {
            log.error("Job {} has failed {} times in a row for marketplace {}: {}", c.jobKey(), failures, c.tenantId(), note);
        } else if (failed) {
            log.warn("Job {} for marketplace {}: {} ({})", c.jobKey(), c.tenantId(), status, note);
        }
    }

    /** Runs whose answer can no longer come (this instance stopped mid-call) are closed. */
    private void abandonStale() {
        Duration longest = catalogue.all().values().stream().map(JobDefinition::timeout).max(Duration::compareTo).orElse(Duration.ofMinutes(1));
        jdbc.sql("""
                        update job_runs set status = 'ABANDONED', finished_at = :now,
                            note = 'The scheduler stopped before the answer arrived; the job runs again on schedule.'
                        where status = 'RUNNING' and started_at < :before""")
                .param("now", Timestamp.from(clock.instant()))
                .param("before", Timestamp.from(clock.instant().minus(longest).minus(LEASE_MARGIN).minus(LEASE_MARGIN))).update();
    }

    /** Run history older than {@code keep-runs} goes, a batch at a time, every night. */
    @Scheduled(cron = "${mvm.scheduler.purge-cron:0 45 2 * * *}")
    public void purge() {
        Instant before = clock.instant().minus(properties.keepRuns());
        int n;
        do {
            n = jdbc.sql("delete from job_runs where id in (select id from job_runs where started_at < :b and status <> 'RUNNING' limit 5000)")
                    .param("b", Timestamp.from(before)).update();
        } while (n == 5000);
    }

    @PreDestroy
    void stop() throws InterruptedException {
        workers.shutdown();
        workers.awaitTermination(30, TimeUnit.SECONDS);
    }

    private static String rootMessage(Throwable ex) {
        Throwable t = ex;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.getClass().getSimpleName() + (t.getMessage() == null ? "" : " " + t.getMessage());
    }

    private static String truncate(String s) {
        return s.length() > 400 ? s.substring(0, 400) : s;
    }
}
