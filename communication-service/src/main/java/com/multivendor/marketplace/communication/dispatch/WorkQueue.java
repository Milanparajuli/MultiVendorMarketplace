package com.multivendor.marketplace.communication.dispatch;

import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The current marketplace's due work ({@code work_items}, in its own database). Claiming moves an item's due time past a lease,
 * so two dispatchers (two instances) never take the same item, and an item whose worker died is taken again later.
 */
@Component
public class WorkQueue {

    public enum Task { EXPAND, SEND, MAIL }

    /** After a failure: 30 s, 2 min, 10 min, 1 h, 6 h; then the work is given up. */
    static final List<Duration> BACKOFF = List.of(Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofMinutes(10),
            Duration.ofHours(1), Duration.ofHours(6));
    static final Duration LEASE = Duration.ofMinutes(2);

    private final JdbcClient jdbc;
    private final Clock clock;
    /** Marketplaces that queued work since the dispatcher last looked (marked after commit). */
    private final java.util.Set<String> pending = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public WorkQueue(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** In the caller's transaction, for the current marketplace. */
    public void add(Task task, UUID refId) {
        jdbc.sql("""
                        insert into work_items (id, tenant_key, task, ref_id, next_attempt_at, created_at)
                        values (:id, :tenant, :task, :ref, :now, :now) on conflict (task, ref_id) do nothing""")
                .param("id", UuidV7.generate()).param("tenant", TenantContext.current()).param("task", task.name())
                .param("ref", refId).param("now", Timestamp.from(clock.instant()))
                .update();
        String tenant = TenantContext.current();
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            pending.add(tenant);
                        }
                    });
        } else {
            pending.add(tenant);
        }
    }

    /** The marketplaces that queued work since the last call. */
    List<String> drainPending() {
        List<String> keys = List.copyOf(pending);
        keys.forEach(pending::remove);
        return keys;
    }

    public List<Item> claim(int max) {
        Instant now = clock.instant();
        return jdbc.sql("""
                        update work_items set next_attempt_at = :lease
                        where id in (select id from work_items where next_attempt_at <= :now
                                     order by next_attempt_at limit :n for update skip locked)
                        returning id, tenant_key, task, ref_id, attempts""")
                .param("lease", Timestamp.from(now.plus(LEASE))).param("now", Timestamp.from(now)).param("n", max)
                .query((rs, i) -> new Item(rs.getObject("id", UUID.class), rs.getString("tenant_key"), Task.valueOf(rs.getString("task")),
                        rs.getObject("ref_id", UUID.class), rs.getInt("attempts")))
                .list();
    }

    public void done(Item item) {
        jdbc.sql("delete from work_items where id = :id").param("id", item.id()).update();
    }

    /** @return false when the work has used every retry: the caller marks it failed and calls {@link #done}. */
    public boolean retry(Item item, String error) {
        if (item.attempts() >= BACKOFF.size()) {
            return false;
        }
        jdbc.sql("update work_items set attempts = attempts + 1, next_attempt_at = :at, last_error = :error where id = :id")
                .param("at", Timestamp.from(clock.instant().plus(BACKOFF.get(item.attempts()))))
                .param("error", error.length() > 300 ? error.substring(0, 300) : error).param("id", item.id())
                .update();
        return true;
    }

    public record Item(UUID id, String tenant, Task task, UUID refId, int attempts) {
    }
}
