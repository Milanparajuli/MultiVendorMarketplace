package com.multivendor.marketplace.shared.persistence.event;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Records each received event id once (inbox) and dispatches it to its handler in the same transaction. */
public class InboundEventService {

    private static final Logger log = LoggerFactory.getLogger(InboundEventService.class);

    private final JdbcClient jdbc;
    private final Map<String, EventHandler> handlers;
    private final Clock clock;
    private final java.util.function.Supplier<List<String>> marketplaces;

    /** @param marketplaces the marketplaces whose databases have an inbox (empty for a service without tenancy) */
    public InboundEventService(JdbcClient jdbc, List<EventHandler> handlers, Clock clock,
                               java.util.function.Supplier<List<String>> marketplaces) {
        this.marketplaces = marketplaces;
        this.jdbc = jdbc;
        this.handlers = handlers.stream().collect(Collectors.toUnmodifiableMap(EventHandler::eventType, Function.identity()));
        this.clock = clock;
    }

    /**
     * Received ids are remembered for 30 days. Senders retry with backoff capped at 10 minutes, so a duplicate
     * arriving later than that is practically impossible; handlers still compare {@code occurredAt} to be safe.
     */
    @Scheduled(cron = "${mvm.inbox.purge-cron:0 23 * * * *}")
    public void purgeOld() {
        purgeHere();
        for (String key : marketplaces.get()) {
            try {
                com.multivendor.marketplace.shared.persistence.tenant.TenantRoutingDataSource.visiting(
                        () -> com.multivendor.marketplace.shared.kernel.tenant.TenantContext.run(key, this::purgeHere));
            } catch (RuntimeException ex) {
                log.warn("Could not purge the inbox of marketplace {}", key, ex);
            }
        }
    }

    private void purgeHere() {
        jdbc.sql("delete from inbox_events where received_at < :cutoff")
                .param("cutoff", Timestamp.from(clock.instant().minus(Duration.ofDays(30))))
                .update();
    }

    /** @return {@code false} if the event had already been processed */
    @Transactional
    public boolean receive(EventEnvelope event) {
        EventHandler expected = handlers.get(event.type());
        if (expected != null && !expected.source().equals(event.source())) {
            log.warn("Refused event type {} from {}; only {} may send it", event.type(), event.source(), expected.source());
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        int inserted = jdbc.sql("""
                        insert into inbox_events (id, event_type, source, received_at)
                        values (:id, :type, :source, :now)
                        on conflict (id) do nothing
                        """)
                .param("id", event.id()).param("type", event.type()).param("source", event.source())
                .param("now", Timestamp.from(clock.instant()))
                .update();
        if (inserted == 0) {
            return false;
        }
        EventHandler handler = handlers.get(event.type());
        if (handler == null) {
            log.warn("No handler for event type {} from {}; recorded and ignored", event.type(), event.source());
            return true;
        }
        handler.handle(event);
        return true;
    }
}
