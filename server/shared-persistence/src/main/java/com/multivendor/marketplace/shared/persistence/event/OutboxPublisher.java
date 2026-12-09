package com.multivendor.marketplace.shared.persistence.event;

import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Records an event in the caller's transaction (transactional outbox): the event exists if and only if the
 * change that caused it is committed. {@link OutboxRelay} delivers it afterwards, retrying until it succeeds.
 */
public class OutboxPublisher {

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;
    private final OutboxProperties properties;
    private final Clock clock;

    public OutboxPublisher(JdbcClient jdbc, JsonMapper jsonMapper, OutboxProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID publish(String type, Object aggregateId, Object payload) {
        // An undeclared type is a configuration mistake (often a typo) that would silently drop the event forever.
        List<String> subscribers = properties.subscribers().get(type);
        if (subscribers == null) {
            throw new IllegalStateException("Event type '" + type + "' is not declared under mvm.outbox.subscribers; "
                    + "declare it, with [] if nothing consumes it yet");
        }
        UUID id = UuidV7.generate();
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                        insert into outbox_events (id, event_type, aggregate_id, payload, occurred_at, tenant_id)
                        values (:id, :type, :aggregateId, cast(:payload as jsonb), :occurredAt, :tenant)
                        """)
                .param("tenant", com.multivendor.marketplace.shared.kernel.tenant.TenantContext.current())
                .param("id", id).param("type", type).param("aggregateId", String.valueOf(aggregateId))
                .param("payload", jsonMapper.writeValueAsString(payload)).param("occurredAt", now)
                .update();
        for (String subscriber : subscribers) {
            jdbc.sql("""
                            insert into outbox_deliveries (event_id, subscriber, attempts, next_attempt_at)
                            values (:id, :subscriber, 0, :now)
                            """)
                    .param("id", id).param("subscriber", subscriber).param("now", now)
                    .update();
        }
        return id;
    }

    Instant now() {
        return clock.instant();
    }
}
