package com.multivendor.marketplace.communication.mail;

import com.multivendor.marketplace.communication.CommunicationErrorCode;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The current marketplace's SMTP account. Without one (or switched off) a marketplace sends no email. */
@Component
public class MailSettings {

    /** Mail submission ports only, so a settings form cannot be used to reach other services. */
    private static final Set<Integer> PORTS = Set.of(25, 465, 587, 2525);

    /** @param passwordSet whether a password is stored; the password itself is never returned */
    public record View(boolean enabled, String host, int port, String security, String username, boolean passwordSet,
                       String fromAddress, String fromName, Instant updatedAt, Instant lastSentAt, String lastError) {
    }

    /** @param password null or blank keeps the stored one, which is only allowed for the same host and username */
    public record Change(boolean enabled, String host, int port, String security, String username, String password,
                         String fromAddress, String fromName) {

        @Override
        public String toString() {
            return "Change[host=" + host + ", username=" + username + ", password=***]";
        }
    }

    /** A marketplace's own account, ready to send with. */
    public record Account(JavaMailSender sender, String fromAddress, String fromName) {
    }

    private record Row(boolean enabled, String host, int port, String security, String username, String sealed,
                       String fromAddress, String fromName, Instant updatedAt) {
    }

    private record Cached(Instant updatedAt, Account account) {
    }

    private final JdbcClient jdbc;
    private final MailKey key;
    private final AuditTrail audit;
    private final Clock clock;
    private final Map<UUID, Cached> senders = new ConcurrentHashMap<>();

    MailSettings(JdbcClient jdbc, MailKey key, AuditTrail audit, Clock clock) {
        this.jdbc = jdbc;
        this.key = key;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Optional<View> view() {
        return row().map(r -> {
            var last = jdbc.sql("select last_sent_at, last_error from mail_settings where id = 1")
                    .query((rs, n) -> new Object[]{rs.getTimestamp(1), rs.getString(2)}).single();
            return new View(r.enabled(), r.host(), r.port(), r.security(), r.username(), true, r.fromAddress(), r.fromName(),
                    r.updatedAt(), last[0] == null ? null : ((Timestamp) last[0]).toInstant(), (String) last[1]);
        });
    }

    /** A marketplace sends only through its own server: there is no shared one to fall back to. */
    public void requireConfigured() {
        if (TenantContext.current() != null && !TenantContext.isPlatform() && !configured()) {
            throw new BusinessException(CommunicationErrorCode.MAIL_NOT_CONFIGURED);
        }
    }

    public boolean configured() {
        return row().filter(Row::enabled).isPresent();
    }

    public void sent() {
        jdbc.sql("update mail_settings set last_sent_at = :now, last_error = null where id = 1")
                .param("now", Timestamp.from(clock.instant())).update();
    }

    public void sendFailed(String error) {
        jdbc.sql("update mail_settings set last_error = :e where id = 1")
                .param("e", error.substring(0, Math.min(300, error.length()))).update();
    }

    @Transactional
    public void save(Change change) {
        String host = change.host().strip().toLowerCase();
        String username = change.username().strip();
        if (!PORTS.contains(change.port()) || !publicHost(host)) {
            throw new BusinessException(CommunicationErrorCode.MAIL_SERVER_NOT_ALLOWED);
        }
        Optional<Row> before = row();
        String sealed;
        if (change.password() == null || change.password().isBlank()) {
            // A kept password must not be sent to a different server or account than the one it was entered for.
            sealed = before.filter(r -> r.host().equals(host) && r.username().equals(username)).map(Row::sealed)
                    .orElseThrow(() -> new BusinessException(CommunicationErrorCode.MAIL_PASSWORD_REQUIRED));
        } else {
            // Gmail shows app passwords in groups of four; the spaces are not part of them.
            String password = host.endsWith("gmail.com") ? change.password().replace(" ", "") : change.password();
            sealed = key.seal(password, context());
        }
        jdbc.sql("""
                        insert into mail_settings (id, enabled, host, port, security, username, password_sealed, from_address, from_name, updated_at)
                        values (1, :enabled, :host, :port, :security, :username, :password, :from, :fromName, :now)
                        on conflict (id) do update set enabled = excluded.enabled, host = excluded.host, port = excluded.port,
                            security = excluded.security, username = excluded.username, password_sealed = excluded.password_sealed,
                            from_address = excluded.from_address, from_name = excluded.from_name, updated_at = excluded.updated_at,
                            last_error = null""")
                .param("enabled", change.enabled()).param("host", host).param("port", change.port())
                .param("security", change.security()).param("username", username).param("password", sealed)
                .param("from", change.fromAddress().strip()).param("fromName", change.fromName())
                .param("now", Timestamp.from(clock.instant())).update();
        audit.record("MAIL_SETTINGS_CHANGED", "MAIL_SETTINGS", TenantContext.requireTenantId(),
                Map.of("host", host, "username", username, "enabled", change.enabled()));
    }

    /** The current marketplace's own account, when it has one switched on. */
    public Optional<Account> account() {
        if (TenantContext.current() == null || TenantContext.isPlatform()) {
            return Optional.empty();
        }
        UUID tenant = TenantContext.requireTenantId();
        return row().filter(Row::enabled).map(r -> senders.compute(tenant, (id, cached) ->
                cached != null && cached.updatedAt().equals(r.updatedAt()) ? cached : new Cached(r.updatedAt(), build(r))).account());
    }

    private Account build(Row r) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(r.host());
        sender.setPort(r.port());
        sender.setUsername(r.username());
        sender.setPassword(key.open(r.sealed(), context()));
        sender.setDefaultEncoding("UTF-8");
        Properties p = sender.getJavaMailProperties();
        p.put("mail.smtp.auth", "true");
        if ("SSL".equals(r.security())) {
            p.put("mail.smtp.ssl.enable", "true");
        } else {
            p.put("mail.smtp.starttls.enable", "true");
            p.put("mail.smtp.starttls.required", "true");
        }
        p.put("mail.smtp.ssl.checkserveridentity", "true");
        p.put("mail.smtp.connectiontimeout", "5000");
        p.put("mail.smtp.timeout", "10000");
        p.put("mail.smtp.writetimeout", "10000");
        return new Account(sender, r.fromAddress(), r.fromName());
    }

    private static boolean publicHost(String host) {
        try {
            return Arrays.stream(InetAddress.getAllByName(host)).noneMatch(a -> a.isLoopbackAddress() || a.isAnyLocalAddress()
                    || a.isSiteLocalAddress() || a.isLinkLocalAddress() || a.isMulticastAddress()
                    || (a.getAddress().length == 16 && (a.getAddress()[0] & 0xfe) == 0xfc));
        } catch (UnknownHostException e) {
            return false;
        }
    }

    private static String context() {
        return "mail-password:" + TenantContext.requireTenantId();
    }

    private Optional<Row> row() {
        return jdbc.sql("""
                        select enabled, host, port, security, username, password_sealed, from_address, from_name, updated_at
                        from mail_settings where id = 1""")
                .query((rs, n) -> new Row(rs.getBoolean(1), rs.getString(2), rs.getInt(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getString(7), rs.getString(8), rs.getTimestamp(9).toInstant()))
                .optional();
    }
}
