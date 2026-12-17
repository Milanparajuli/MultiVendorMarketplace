package com.multivendor.marketplace.communication.mail;

import com.multivendor.marketplace.communication.channel.DeliveryException;
import com.multivendor.marketplace.communication.channel.EmailMessage;
import com.multivendor.marketplace.communication.channel.MailGateway;
import com.multivendor.marketplace.communication.dispatch.WorkQueue;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Emails that must not be kept in plain form (codes, secret links), queued so the caller never waits for the mail
 * server. The dispatcher sends them and retries; a message past its expiry is dropped.
 */
@Component
public class MailOutbox {

    private final JdbcClient jdbc;
    private final MailKey key;
    private final MailGateway mail;
    private final WorkQueue queue;
    private final JsonMapper json;
    private final Clock clock;

    private final MailSettings settings;

    MailOutbox(MailSettings settings, JdbcClient jdbc, MailKey key, MailGateway mail, WorkQueue queue, JsonMapper json, Clock clock) {
        this.settings = settings;
        this.jdbc = jdbc;
        this.key = key;
        this.mail = mail;
        this.queue = queue;
        this.json = json;
        this.clock = clock;
    }

    /** Joins the caller's transaction: the email is queued exactly when the caller's change is saved. */
    @Transactional
    public void add(EmailMessage message, Instant expiresAt) {
        settings.requireConfigured();
        UUID id = UuidV7.generate();
        jdbc.sql("insert into mail_outbox (id, sealed, expires_at, created_at) values (:id, :sealed, :expires, :now)")
                .param("id", id).param("sealed", key.seal(json.writeValueAsString(message), context(id)))
                .param("expires", Timestamp.from(expiresAt)).param("now", Timestamp.from(clock.instant())).update();
        queue.add(WorkQueue.Task.MAIL, id);
    }

    /** Throws when the mail server refuses, so the dispatcher retries. */
    public void send(UUID id) {
        var row = jdbc.sql("select sealed, expires_at from mail_outbox where id = :id").param("id", id)
                .query((rs, n) -> new Waiting(rs.getString(1), rs.getTimestamp(2).toInstant())).optional().orElse(null);
        if (row == null) {
            return;
        }
        if (row.expiresAt().isAfter(clock.instant())) {
            try {
                mail.send(json.readValue(key.open(row.sealed(), context(id)), EmailMessage.class));
            } catch (DeliveryException e) {
                settings.sendFailed(e.getMessage());
                throw e;
            }
            settings.sent();
        }
        discard(id);
    }

    public void discard(UUID id) {
        jdbc.sql("delete from mail_outbox where id = :id").param("id", id).update();
    }

    private static String context(UUID id) {
        return "mail-outbox:" + TenantContext.requireTenantId() + ":" + id;
    }

    private record Waiting(String sealed, Instant expiresAt) {
    }
}
