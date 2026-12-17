package com.multivendor.marketplace.communication.dispatch;

import com.multivendor.marketplace.communication.mail.EmailTemplates;
import com.multivendor.marketplace.communication.mail.MailSettings;
import com.multivendor.marketplace.communication.channel.DeliveryException;
import com.multivendor.marketplace.communication.channel.EmailLayout;
import com.multivendor.marketplace.communication.channel.MailGateway;
import com.multivendor.marketplace.communication.channel.PushGateway;
import com.multivendor.marketplace.communication.client.AuthUsersClient;
import com.multivendor.marketplace.communication.client.DevicePushClient;
import com.multivendor.marketplace.communication.config.Marketplaces;
import com.multivendor.marketplace.communication.notify.NotificationKind;
import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Delivers one notification by one channel. Email goes to the account's current address (asked from auth-service at
 * send time, so a changed address is respected); push goes to every signed-in device with a token. Nothing to send to
 * (disabled or deleted account, no device) is SKIPPED, not failed.
 */
@Component
class Sender {

    private static final Logger log = LoggerFactory.getLogger(Sender.class);

    private final JdbcClient jdbc;
    private final AuthUsersClient users;
    private final DevicePushClient devices;
    private final MailGateway mail;
    private final PushGateway push;
    private final Marketplaces marketplaces;
    private final Clock clock;
    private final EmailTemplates templates;
    private final MailSettings settings;

    Sender(JdbcClient jdbc, AuthUsersClient users, DevicePushClient devices, MailGateway mail, PushGateway push,
           Marketplaces marketplaces, Clock clock, EmailTemplates templates, MailSettings settings) {
        this.settings = settings;
        this.templates = templates;
        this.jdbc = jdbc;
        this.users = users;
        this.devices = devices;
        this.mail = mail;
        this.push = push;
        this.marketplaces = marketplaces;
        this.clock = clock;
    }

    void send(UUID deliveryId) {
        Delivery d = jdbc.sql("""
                        select d.channel, d.status, n.id as notification_id, n.user_id, n.kind, n.title, n.body, n.link
                        from deliveries d join notifications n on n.id = d.notification_id where d.id = :id""")
                .param("id", deliveryId)
                .query((rs, i) -> new Delivery(rs.getString("channel"), rs.getString("status"), rs.getObject("notification_id", UUID.class),
                        rs.getObject("user_id", UUID.class), NotificationKind.valueOf(rs.getString("kind")), rs.getString("title"),
                        rs.getString("body"), rs.getString("link")))
                .optional().orElse(null);
        if (d == null || !"PENDING".equals(d.status())) {
            return;
        }
        boolean sent = "EMAIL".equals(d.channel()) ? email(d) : push(d);
        finish(deliveryId, sent ? "SENT" : "SKIPPED", null);
    }

    void giveUp(UUID deliveryId, String error) {
        finish(deliveryId, "FAILED", error);
    }

    private boolean email(Delivery d) {
        AuthUsersClient.UserContact user = contact(d.userId());
        if (user == null || !user.active() || !settings.configured()) {
            return false;
        }
        String marketplace = marketplaces.name();
        var wording = templates.render(d.kind().name(), Map.of("name", user.fullName() == null ? "" : user.fullName(),
                "marketplace", marketplace, "title", d.title(), "message", d.body()));
        mail.send(EmailLayout.to(user.email(), marketplace).name(user.fullName())
                .button(d.kind().button(), d.link() == null ? null : marketplaces.url(d.link()))
                .build(wording.subject(), wording.paragraphs(), wording.footer()));
        return true;
    }

    private boolean push(Delivery d) {
        if (!push.enabled()) {
            return false;
        }
        List<DevicePushClient.PushTarget> targets = InternalResponses.data(devices.forUser(d.userId()));
        Map<String, String> data = Map.of("notificationId", d.notificationId().toString(), "kind", d.kind().name(),
                "link", d.link() == null ? "" : d.link());
        boolean any = false;
        DeliveryException failure = null;
        for (DevicePushClient.PushTarget target : targets) {
            try {
                if (push.send(target.token(), d.title(), d.body(), data) == PushGateway.PushResult.SENT) {
                    any = true;
                } else {
                    forget(target.token());
                }
            } catch (DeliveryException e) {
                failure = e;
            }
        }
        if (!any && failure != null) {
            throw failure;
        }
        return any;
    }

    private AuthUsersClient.UserContact contact(UUID userId) {
        try {
            return InternalResponses.data(users.get(userId));
        } catch (BusinessException e) {
            if (e.getErrorCode().httpStatus().value() == 404) {
                return null;
            }
            throw e;
        }
    }

    private void forget(String token) {
        try {
            devices.forget(new DevicePushClient.ForgetRequest(token));
        } catch (RuntimeException e) {
            log.warn("Could not forget a rejected push token: {}", e.getMessage());
        }
    }

    private void finish(UUID deliveryId, String status, String error) {
        jdbc.sql("""
                        update deliveries set status = :status, last_error = :error, attempts = attempts + 1,
                               sent_at = case when :status = 'SENT' then :now else sent_at end, updated_at = :now
                        where id = :id and status = 'PENDING'""")
                .param("status", status).param("error", error == null ? null : error.substring(0, Math.min(300, error.length())))
                .param("now", Timestamp.from(clock.instant())).param("id", deliveryId)
                .update();
    }

    private record Delivery(String channel, String status, UUID notificationId, UUID userId, NotificationKind kind, String title,
                            String body, String link) {
    }
}
