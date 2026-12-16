package com.multivendor.marketplace.shared.persistence.event;

import com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Delivers outbox events to subscribers, at least once. Deliveries are claimed with a short lease
 * ({@code FOR UPDATE SKIP LOCKED}), so several instances can relay in parallel without sending the same
 * delivery twice at the same time, and no database connection is held during the HTTP call.
 * Failed deliveries are retried with exponential backoff (2 s doubling, capped at 10 minutes), forever.
 *
 * <p>Events of a marketplace are in its own database. Each poll relays the service's own database and the
 * marketplaces that published since the last poll ({@link OutboxSignals}); every {@link #FULL_SWEEP} it goes
 * through all of them, for retries and for events another instance recorded.
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(10);
    private static final int WARN_AFTER_ATTEMPTS = 10;
    private static final Duration RETENTION = Duration.ofDays(7);
    static final Duration FULL_SWEEP = Duration.ofSeconds(30);

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;
    private final OutboxProperties properties;
    private final InternalRestClientFactory clients;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Map<String, RestClient> clientBySubscriber = new ConcurrentHashMap<>();
    private final OutboxSignals signals;
    private final java.util.function.Supplier<List<String>> marketplaces;
    private volatile Instant nextFullSweep = Instant.MIN;

    /** @param marketplaces the marketplaces whose databases hold events (empty for a service without tenancy) */
    public OutboxRelay(JdbcClient jdbc, JsonMapper jsonMapper, OutboxProperties properties,
                       InternalRestClientFactory clients, TransactionTemplate tx, Clock clock,
                       OutboxSignals signals, java.util.function.Supplier<List<String>> marketplaces) {
        this.signals = signals;
        this.marketplaces = marketplaces;
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
        this.clients = clients;
        this.tx = tx;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${mvm.outbox.poll-interval:1s}", initialDelayString = "${mvm.outbox.initial-delay:5s}")
    public void relay() {
        Instant now = clock.instant();
        boolean full = !now.isBefore(nextFullSweep);
        if (full) {
            nextFullSweep = now.plus(FULL_SWEEP);
        }
        sweep(full);
    }

    /** Delivers everything due now, in every database; returns how many deliveries were attempted. For tests and manual runs. */
    public int relayOnce() {
        return sweep(true);
    }

    private int sweep(boolean all) {
        int attempted = relayHere();
        List<String> keys = all ? marketplaces.get() : signals.drain();
        for (String key : keys) {
            try {
                // A full sweep visits every marketplace: short-lived connections. Ones that just published use their pool.
                int n = all ? com.multivendor.marketplace.shared.persistence.tenant.TenantRoutingDataSource.visiting(
                        () -> com.multivendor.marketplace.shared.kernel.tenant.TenantContext.call(key, this::relayHere))
                        : com.multivendor.marketplace.shared.kernel.tenant.TenantContext.call(key, this::relayHere);
                attempted += n;
                if (n >= properties.batchSize()) {
                    signals.published(key);    // more waiting: next poll, not next sweep
                }
            } catch (RuntimeException ex) {
                log.warn("Could not relay events of marketplace {}; trying again later", key, ex);
            }
        }
        return attempted;
    }

    /** One batch from the current database (the marketplace's, or the service's own without one). */
    private int relayHere() {
        List<Claimed> batch = claim();
        batch.forEach(this::deliver);
        return batch.size();
    }

    private List<Claimed> claim() {
        Instant now = clock.instant();
        return tx.execute(status -> jdbc.sql("""
                        update outbox_deliveries d
                        set lease_until = :leaseUntil, attempts = d.attempts + 1
                        from outbox_events e
                        where e.id = d.event_id
                          and (d.event_id, d.subscriber) in (
                              select event_id, subscriber from outbox_deliveries
                              where delivered_at is null and next_attempt_at <= :now
                                and (lease_until is null or lease_until < :now)
                              order by next_attempt_at
                              limit :batch
                              for update skip locked)
                        returning d.event_id, d.subscriber, d.attempts, e.event_type, e.aggregate_id, e.occurred_at,
                                  e.payload::text as payload, e.tenant_id
                        """)
                .param("leaseUntil", Timestamp.from(now.plus(properties.leaseDuration())))
                .param("now", Timestamp.from(now))
                .param("batch", properties.batchSize())
                .query((rs, n) -> new Claimed(rs.getObject("event_id", UUID.class), rs.getString("subscriber"),
                        rs.getInt("attempts"), rs.getString("event_type"), rs.getString("aggregate_id"),
                        rs.getTimestamp("occurred_at").toInstant(), rs.getString("payload"), rs.getString("tenant_id")))
                .list());
    }

    private void deliver(Claimed d) {
        EventEnvelope envelope = new EventEnvelope(d.eventId(), d.type(), d.aggregateId(), properties.source(),
                d.occurredAt(), jsonMapper.readTree(d.payload()), d.tenant());
        try {
            client(d.subscriber()).post().uri("/internal/v1/events")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(envelope)
                    .retrieve()
                    .toBodilessEntity();
            jdbc.sql("""
                            update outbox_deliveries set delivered_at = :now, lease_until = null, last_error = null
                            where event_id = :id and subscriber = :subscriber
                            """)
                    .param("now", Timestamp.from(clock.instant())).param("id", d.eventId()).param("subscriber", d.subscriber())
                    .update();
        } catch (RuntimeException ex) {
            Duration backoff = backoff(d.attempts());
            String error = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            jdbc.sql("""
                            update outbox_deliveries set next_attempt_at = :next, lease_until = null, last_error = :error
                            where event_id = :id and subscriber = :subscriber
                            """)
                    .param("next", Timestamp.from(clock.instant().plus(backoff)))
                    .param("error", error.length() > 500 ? error.substring(0, 500) : error)
                    .param("id", d.eventId()).param("subscriber", d.subscriber())
                    .update();
            if (d.attempts() >= WARN_AFTER_ATTEMPTS) {
                log.error("Event {} ({}) still not delivered to {} after {} attempts: {}", d.eventId(), d.type(),
                        d.subscriber(), d.attempts(), error);
            } else {
                log.warn("Event {} ({}) delivery to {} failed, retry in {}: {}", d.eventId(), d.type(), d.subscriber(),
                        backoff, error);
            }
        }
    }

    /** Delivered events are kept for a week for troubleshooting, then removed. Undelivered ones are never removed. */
    @Scheduled(cron = "${mvm.outbox.purge-cron:0 17 * * * *}")
    public void purgeDelivered() {
        purgeHere();
        for (String key : marketplaces.get()) {
            try {
                com.multivendor.marketplace.shared.persistence.tenant.TenantRoutingDataSource.visiting(
                        () -> com.multivendor.marketplace.shared.kernel.tenant.TenantContext.run(key, this::purgeHere));
            } catch (RuntimeException ex) {
                log.warn("Could not purge delivered events of marketplace {}", key, ex);
            }
        }
    }

    private void purgeHere() {
        int removed = jdbc.sql("""
                        delete from outbox_events e
                        where e.occurred_at < :cutoff
                          and not exists (select 1 from outbox_deliveries d where d.event_id = e.id and d.delivered_at is null)
                        """)
                .param("cutoff", Timestamp.from(clock.instant().minus(RETENTION)))
                .update();
        if (removed > 0) {
            log.info("Removed {} delivered outbox events older than {}", removed, RETENTION);
        }
    }

    static Duration backoff(int attempts) {
        long seconds = 1L << Math.min(attempts, 20);
        return seconds >= MAX_BACKOFF.toSeconds() ? MAX_BACKOFF : Duration.ofSeconds(seconds);
    }

    private RestClient client(String subscriber) {
        return clientBySubscriber.computeIfAbsent(subscriber, name -> clients.create(properties.endpoints().get(name)));
    }

    private record Claimed(UUID eventId, String subscriber, int attempts, String type, String aggregateId,
                           Instant occurredAt, String payload, String tenant) {
    }
}
