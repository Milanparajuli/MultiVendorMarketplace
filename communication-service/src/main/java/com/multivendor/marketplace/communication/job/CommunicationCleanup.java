package com.multivendor.marketplace.communication.job;

import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import com.multivendor.marketplace.shared.persistence.job.JobResult;
import com.multivendor.marketplace.shared.persistence.job.JobRun;
import com.multivendor.marketplace.shared.persistence.job.TenantJob;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * communication.cleanup: forgets one-time codes after a day and notifications after 180 days (with their deliveries),
 * a batch at a time.
 */
@Component
public class CommunicationCleanup implements TenantJob {

    static final Duration KEEP_CODES = Duration.ofDays(1);
    static final Duration KEEP_NOTIFICATIONS = Duration.ofDays(180);
    private static final int BATCH = 1000;

    private final JdbcClient jdbc;
    private final Clock clock;

    public CommunicationCleanup(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public String key() {
        return "communication.cleanup";
    }

    @Override
    public String description() {
        return "Deletes one-time codes after a day and notifications after 180 days.";
    }

    @Override
    public Set<TenantStatus> runsWhen() {
        return EnumSet.of(TenantStatus.ACTIVE, TenantStatus.OVERDUE, TenantStatus.SUSPENDED);
    }

    @Override
    public JobResult run(JobRun run) {
        Instant now = clock.instant();
        int total = purge("one_time_codes", now.minus(KEEP_CODES), run);
        total += purge("mail_outbox", now.minus(KEEP_CODES), run);
        total += purge("notification_requests", now.minus(KEEP_NOTIFICATIONS), run);
        return JobResult.done(total, total >= run.maxItems());
    }

    private int purge(String table, Instant before, JobRun run) {
        int total = 0;
        int n;
        do {
            // table is one of the constants above, never input.
            n = jdbc.sql("delete from " + table + " where ctid in (select ctid from " + table + " where created_at < :t limit :n)")
                    .param("t", Timestamp.from(before)).param("n", BATCH).update();
            total += n;
        } while (n == BATCH && total < run.maxItems() && run.hasTime(clock));
        return total;
    }
}
