package com.multivendor.marketplace.communication.code;

import com.multivendor.marketplace.communication.mail.EmailTemplates;
import com.multivendor.marketplace.communication.mail.MailOutbox;
import com.multivendor.marketplace.communication.CommunicationErrorCode;
import com.multivendor.marketplace.communication.config.Marketplaces;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One-time codes sent by email: six digits, valid {@link #VALID} and for {@link #MAX_ATTEMPTS} guesses, at most one
 * per {@link #COOLDOWN} and {@link #MAX_PER_HOUR} an hour per user and purpose. A new code replaces the previous one.
 */
@Service
public class OneTimeCodes {

    static final Duration VALID = Duration.ofMinutes(10);
    static final Duration COOLDOWN = Duration.ofSeconds(60);
    static final int MAX_PER_HOUR = 5;
    static final int MAX_ATTEMPTS = 5;

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final CodeHasher hasher;
    private final MailOutbox outbox;
    private final Marketplaces marketplaces;
    private final AuditTrail audit;
    private final Clock clock;
    private final EmailTemplates templates;

    public OneTimeCodes(JdbcClient jdbc, TransactionTemplate tx, CodeHasher hasher, MailOutbox outbox, Marketplaces marketplaces,
                        AuditTrail audit, Clock clock,
                        EmailTemplates templates) {
        this.templates = templates;
        this.jdbc = jdbc;
        this.tx = tx;
        this.hasher = hasher;
        this.outbox = outbox;
        this.marketplaces = marketplaces;
        this.audit = audit;
        this.clock = clock;
    }

    /** Creates a code and queues its email; the answer does not wait for the mail server. */
    public Issued send(CodePurpose purpose, UUID userId, String email, String fullName) {
        String code = hasher.newCode();
        Instant now = clock.instant();
        UUID id = UuidV7.generate();
        tx.executeWithoutResult(status -> {
            jdbc.sql("select pg_advisory_xact_lock(hashtext(:k))").param("k", "code:" + userId + ":" + purpose).query().singleRow();
            Map<String, Object> recent = jdbc.sql("""
                            select max(created_at) as latest, count(*) as sent from one_time_codes
                            where user_id = :user and purpose = :purpose and created_at > :hourAgo""")
                    .param("user", userId).param("purpose", purpose.name()).param("hourAgo", Timestamp.from(now.minus(Duration.ofHours(1))))
                    .query().singleRow();
            Timestamp latest = (Timestamp) recent.get("latest");
            if (latest != null && latest.toInstant().isAfter(now.minus(COOLDOWN))) {
                throw new BusinessException(CommunicationErrorCode.CODE_RECENTLY_SENT);
            }
            if (((Number) recent.get("sent")).intValue() >= MAX_PER_HOUR) {
                throw new BusinessException(CommunicationErrorCode.CODE_SEND_LIMIT);
            }
            jdbc.sql("""
                            update one_time_codes set expires_at = :now
                            where user_id = :user and purpose = :purpose and used_at is null and expires_at > :now""")
                    .param("user", userId).param("purpose", purpose.name()).param("now", Timestamp.from(now)).update();
            jdbc.sql("""
                            insert into one_time_codes (id, purpose, user_id, code_hash, expires_at, created_at)
                            values (:id, :purpose, :user, :hash, :expires, :now)""")
                    .param("id", id).param("purpose", purpose.name()).param("user", userId)
                    .param("hash", hasher.hash(TenantContext.current(), purpose, userId, code))
                    .param("expires", Timestamp.from(now.plus(VALID))).param("now", Timestamp.from(now)).update();
            outbox.add(CodeEmails.of(templates, purpose, email, fullName, marketplaces.name(), code, VALID.toMinutes()), now.plus(VALID));
            audit.record("CODE_SENT", "USER", userId, Map.of("purpose", purpose.name()));
        });
        return new Issued(now.plus(VALID), now.plus(COOLDOWN));
    }

    /** Uses up the user's current code if it matches; a wrong guess counts even though the call fails. */
    public void verify(CodePurpose purpose, UUID userId, String code) {
        Outcome outcome = tx.execute(status -> check(purpose, userId, code, clock.instant()));
        switch (outcome) {
            case USED -> { }
            case WRONG, NONE -> throw new BusinessException(CommunicationErrorCode.CODE_INVALID);
            case EXHAUSTED -> throw new BusinessException(CommunicationErrorCode.CODE_ATTEMPTS_EXCEEDED);
        }
    }

    private Outcome check(CodePurpose purpose, UUID userId, String code, Instant now) {
        var current = jdbc.sql("""
                        select id, code_hash, attempts from one_time_codes
                        where user_id = :user and purpose = :purpose and used_at is null and expires_at > :now
                        order by created_at desc limit 1 for update""")
                .param("user", userId).param("purpose", purpose.name()).param("now", Timestamp.from(now))
                .query((rs, i) -> new Current(rs.getObject("id", UUID.class), rs.getString("code_hash"), rs.getInt("attempts")))
                .optional();
        if (current.isEmpty()) {
            return Outcome.NONE;
        }
        Current c = current.get();
        if (c.attempts() >= MAX_ATTEMPTS) {
            return Outcome.EXHAUSTED;
        }
        if (hasher.matches(c.hash(), hasher.hash(TenantContext.current(), purpose, userId, code))) {
            jdbc.sql("update one_time_codes set used_at = :now where id = :id").param("now", Timestamp.from(now)).param("id", c.id()).update();
            audit.record("CODE_USED", "USER", userId, Map.of("purpose", purpose.name()));
            return Outcome.USED;
        }
        int attempts = c.attempts() + 1;
        jdbc.sql("update one_time_codes set attempts = :n where id = :id").param("n", attempts).param("id", c.id()).update();
        if (attempts >= MAX_ATTEMPTS) {
            audit.record("CODE_ATTEMPTS_EXCEEDED", "USER", userId, Map.of("purpose", purpose.name()));
            return Outcome.EXHAUSTED;
        }
        return Outcome.WRONG;
    }

    private enum Outcome { USED, WRONG, NONE, EXHAUSTED }

    private record Current(UUID id, String hash, int attempts) {
    }

    public record Issued(Instant expiresAt, Instant resendAfter) {
    }
}
