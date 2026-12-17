package com.multivendor.marketplace.communication.dispatch;

import com.multivendor.marketplace.communication.channel.PushGateway;
import com.multivendor.marketplace.communication.client.AuthUsersClient;
import com.multivendor.marketplace.communication.client.VendorMembersClient;
import com.multivendor.marketplace.communication.notify.AlertSettings;
import com.multivendor.marketplace.communication.notify.NotificationContent;
import com.multivendor.marketplace.communication.notify.NotificationKind;
import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Turns one request into a notification per recipient, with a delivery per channel. A store's recipients are asked
 * from vendor-service first, outside the transaction; a store that no longer exists has nobody to tell.
 */
@Component
class Expander {

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final VendorMembersClient vendors;
    private final AuthUsersClient users;
    private final PushGateway push;
    private final WorkQueue queue;
    private final JsonMapper json;
    private final Clock clock;

    private final AlertSettings alerts;

    Expander(AlertSettings alerts, JdbcClient jdbc, TransactionTemplate tx, VendorMembersClient vendors, AuthUsersClient users, PushGateway push, WorkQueue queue,
             JsonMapper json, Clock clock) {
        this.alerts = alerts;
        this.jdbc = jdbc;
        this.tx = tx;
        this.vendors = vendors;
        this.users = users;
        this.push = push;
        this.queue = queue;
        this.json = json;
        this.clock = clock;
    }

    void expand(UUID requestId) {
        Request r = jdbc.sql("select kind, user_id, vendor_id, permission, role, params::text as params, status from notification_requests where id = :id")
                .param("id", requestId)
                .query((rs, i) -> new Request(NotificationKind.valueOf(rs.getString("kind")), rs.getObject("user_id", UUID.class),
                        rs.getObject("vendor_id", UUID.class), rs.getString("permission"), rs.getString("role"), rs.getString("params"),
                        rs.getString("status")))
                .optional().orElse(null);
        if (r == null || !"PENDING".equals(r.status())) {
            return;
        }
        AlertSettings.StaffAlert choice = r.kind().staff() ? alerts.staff(r.kind()) : null;
        boolean emailed = r.kind().emailed() && (choice == null || choice.email());
        Set<UUID> recipients = choice != null && !choice.enabled() ? Set.of()
                : r.userId() != null ? Set.of(r.userId())
                : r.role() != null ? new LinkedHashSet<>(InternalResponses.data(users.withRole(r.role())))
                : storeMembers(r.vendorId(), r.permission());
        JsonNode params = json.readTree(r.params());
        if (r.kind() == NotificationKind.LOW_STOCK_ADMIN && !recipients.isEmpty()) {
            ((ObjectNode) params).put("store", storeName(UUID.fromString(params.get("vendorId").asString())));
        }
        NotificationContent content = NotificationContent.of(r.kind(), params);
        tx.executeWithoutResult(status -> {
            Instant now = clock.instant();
            for (UUID user : recipients) {
                UUID notification = UuidV7.generate();
                int added = jdbc.sql("""
                                insert into notifications (id, request_id, user_id, kind, title, body, link, created_at)
                                values (:id, :request, :user, :kind, :title, :body, :link, :now) on conflict do nothing""")
                        .param("id", notification).param("request", requestId).param("user", user).param("kind", r.kind().name())
                        .param("title", cut(content.title(), 150)).param("body", cut(content.body(), 600)).param("link", content.link())
                        .param("now", Timestamp.from(now)).update();
                if (added == 0) {
                    continue;
                }
                if (emailed) {
                    delivery(notification, "EMAIL", now);
                }
                if (push.enabled()) {
                    delivery(notification, "PUSH", now);
                }
            }
            jdbc.sql("update notification_requests set status = 'DONE', processed_at = :now where id = :id")
                    .param("now", Timestamp.from(now)).param("id", requestId).update();
        });
    }

    void giveUp(UUID requestId) {
        jdbc.sql("update notification_requests set status = 'FAILED', processed_at = :now where id = :id and status = 'PENDING'")
                .param("now", Timestamp.from(clock.instant())).param("id", requestId).update();
    }

    private Set<UUID> storeMembers(UUID vendorId, String permission) {
        try {
            List<VendorMembersClient.Member> members = InternalResponses.data(vendors.members(vendorId, permission));
            Set<UUID> ids = new LinkedHashSet<>();
            members.forEach(m -> ids.add(m.userId()));
            return ids;
        } catch (BusinessException e) {
            if (e.getErrorCode().httpStatus().value() == 404) {
                return Set.of();
            }
            throw e;
        }
    }

    private String storeName(UUID vendorId) {
        try {
            return InternalResponses.data(vendors.vendor(vendorId)).displayName();
        } catch (BusinessException e) {
            if (e.getErrorCode().httpStatus().value() == 404) {
                return "A store";
            }
            throw e;
        }
    }

    private void delivery(UUID notification, String channel, Instant now) {
        UUID id = UuidV7.generate();
        jdbc.sql("""
                        insert into deliveries (id, notification_id, channel, status, created_at, updated_at)
                        values (:id, :notification, :channel, 'PENDING', :now, :now)""")
                .param("id", id).param("notification", notification).param("channel", channel).param("now", Timestamp.from(now))
                .update();
        queue.add(WorkQueue.Task.SEND, id);
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    private record Request(NotificationKind kind, UUID userId, UUID vendorId, String permission, String role, String params,
                           String status) {
    }
}
