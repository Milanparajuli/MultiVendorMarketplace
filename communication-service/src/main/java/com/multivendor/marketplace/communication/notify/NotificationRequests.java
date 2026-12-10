package com.multivendor.marketplace.communication.notify;

import com.multivendor.marketplace.communication.dispatch.WorkQueue;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Records what to tell whom, inside the event's transaction, and queues it. Nothing is resolved or sent here: that
 * needs other services and happens in {@link com.multivendor.marketplace.communication.dispatch.Dispatcher}.
 * The same event recorded twice is stored once.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class NotificationRequests {

    private final JdbcClient jdbc;
    private final WorkQueue queue;
    private final JsonMapper json;
    private final Clock clock;

    public NotificationRequests(JdbcClient jdbc, WorkQueue queue, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.queue = queue;
        this.json = json;
        this.clock = clock;
    }

    public void toUser(UUID eventId, NotificationKind kind, UUID userId, Map<String, ?> params) {
        record(eventId, kind, userId, null, null, params);
    }

    /** Everyone in the store holding {@code permission} (the owner holds them all). */
    public void toStore(UUID eventId, NotificationKind kind, UUID vendorId, String permission, Map<String, ?> params) {
        record(eventId, kind, null, vendorId, permission, params);
    }

    /** Every active marketplace staff member with this role (e.g. FINANCE), resolved later from auth-service. */
    public void toRole(UUID eventId, NotificationKind kind, String role, Map<String, ?> params) {
        record(eventId, kind, null, null, null, role, params);
    }

    private void record(UUID eventId, NotificationKind kind, UUID userId, UUID vendorId, String permission, Map<String, ?> params) {
        record(eventId, kind, userId, vendorId, permission, null, params);
    }

    private void record(UUID eventId, NotificationKind kind, UUID userId, UUID vendorId, String permission, String role,
                        Map<String, ?> params) {
        UUID id = UuidV7.generate();
        int inserted = jdbc.sql("""
                        insert into notification_requests (id, event_id, kind, user_id, vendor_id, permission, role, params, status, created_at)
                        values (:id, :event, :kind, :user, :vendor, :permission, :role, cast(:params as jsonb), 'PENDING', :now)
                        on conflict do nothing""")
                .param("id", id).param("event", eventId).param("kind", kind.name()).param("user", userId)
                .param("vendor", vendorId).param("permission", permission).param("role", role).param("params", json.writeValueAsString(params))
                .param("now", Timestamp.from(clock.instant()))
                .update();
        if (inserted == 1) {
            queue.add(WorkQueue.Task.EXPAND, id);
        }
    }
}
