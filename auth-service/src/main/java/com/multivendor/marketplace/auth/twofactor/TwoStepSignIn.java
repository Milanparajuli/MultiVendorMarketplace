package com.multivendor.marketplace.auth.twofactor;

import com.multivendor.marketplace.auth.client.CommunicationCodesClient;
import com.multivendor.marketplace.auth.AuthErrorCode;
import com.multivendor.marketplace.auth.token.RefreshTokens;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.FieldEncryptor;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Two-step sign-in with an authenticator app, for any account. Set up (a secret for the app), confirmed with a
 * code (then on, with ten one-time recovery codes), and asked for after the password at every sign-in.
 * Callers check the password where one is needed; this class checks codes.
 */
@Service
public class TwoStepSignIn {

    public static final int RECOVERY_CODES = 10;
    public static final Duration CHALLENGE_TTL = Duration.ofMinutes(5);
    public static final int CHALLENGE_ATTEMPTS = 5;
    private static final String RECOVERY_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    /** How a code was accepted: from the app, or a recovery code (now used up). */
    public enum Proof { APP_CODE, EMAIL_CODE, RECOVERY_CODE }

    /** Where the code at sign-in comes from. */
    public enum Method { APP, EMAIL }

    /** @param recoveryCodesLeft unused recovery codes; 0 when off */
    public record Status(boolean enabled, Instant enabledAt, int recoveryCodesLeft, Method method) {
    }

    /** What the app needs: the secret (to type in) and the otpauth link (for the QR code). */
    public record Setup(String secret, String otpauthUri) {
    }

    private final JdbcClient jdbc;
    private final FieldEncryptor encryptor;
    private final AuditTrail audit;
    private final Clock clock;
    private final CommunicationCodesClient codes;

    public TwoStepSignIn(JdbcClient jdbc, FieldEncryptor encryptor, AuditTrail audit, Clock clock, CommunicationCodesClient codes) {
        this.codes = codes;
        this.jdbc = jdbc;
        this.encryptor = encryptor;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Status status(UUID userId) {
        var on = jdbc.sql("select enabled_at, method from user_two_factor where user_id = :u and enabled_at is not null")
                .param("u", userId).query((rs, n) -> new Status(true, rs.getTimestamp(1).toInstant(), 0, Method.valueOf(rs.getString(2))))
                .optional();
        if (on.isEmpty()) {
            return new Status(false, null, 0, null);
        }
        int left = jdbc.sql("select count(*) from two_factor_recovery_codes where user_id = :u and used_at is null")
                .param("u", userId).query(Integer.class).single();
        return new Status(true, on.get().enabledAt(), left, on.get().method());
    }

    public boolean isOn(UUID userId) {
        return status(userId).enabled();
    }

    /**
     * A new secret for the app; replaces one not yet confirmed. Nothing changes at sign-in until {@link #enable}.
     *
     * @param label  what the app shows (the marketplace's name); the account is shown as {@code account}
     */
    @Transactional
    public Setup start(UUID userId, String account, String label) {
        if (isOn(userId)) {
            throw new BusinessException(AuthErrorCode.TWO_STEP_ALREADY_ON);
        }
        String secret = Totp.newSecret();
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                        insert into user_two_factor (user_id, method, secret_encrypted, enabled_at, last_used_step, created_at, updated_at)
                        values (:u, 'APP', :s, null, 0, :now, :now)
                        on conflict (user_id) do update set method = 'APP', secret_encrypted = excluded.secret_encrypted, last_used_step = 0, updated_at = :now""")
                .param("u", userId).param("s", encryptor.encrypt(secret, context(userId))).param("now", now).update();
        String issuer = label == null || label.isBlank() ? "Marketplace" : label.strip();
        String uri = "otpauth://totp/" + encode(issuer) + ":" + encode(account) + "?secret=" + secret + "&issuer=" + encode(issuer)
                + "&algorithm=SHA1&digits=" + Totp.DIGITS + "&period=" + Totp.STEP_SECONDS;
        return new Setup(secret, uri);
    }

    /** Starts two-step sign-in by email; turned on by {@link #enable} with an emailed code. */
    @Transactional
    public void startEmail(UUID userId) {
        if (isOn(userId)) {
            throw new BusinessException(AuthErrorCode.TWO_STEP_ALREADY_ON);
        }
        jdbc.sql("""
                        insert into user_two_factor (user_id, method, secret_encrypted, enabled_at, last_used_step, created_at, updated_at)
                        values (:u, 'EMAIL', null, null, 0, :now, :now)
                        on conflict (user_id) do update set method = 'EMAIL', secret_encrypted = null, updated_at = :now""")
                .param("u", userId).param("now", Timestamp.from(clock.instant())).update();
    }

    /** Confirms the app works (a current code) and turns two-step sign-in on. Returns the recovery codes, shown once. */
    @Transactional
    public List<String> enable(UUID userId, String code) {
        var pending = jdbc.sql("select method, secret_encrypted, enabled_at is not null, last_used_step from user_two_factor where user_id = :u for update")
                .param("u", userId).query((rs, n) -> new Object[]{rs.getString(1), rs.getString(2), rs.getBoolean(3), rs.getLong(4)}).optional()
                .orElseThrow(() -> new BusinessException(AuthErrorCode.TWO_STEP_NOT_SET_UP));
        if ((boolean) pending[2]) {
            throw new BusinessException(AuthErrorCode.TWO_STEP_ALREADY_ON);
        }
        Instant now = clock.instant();
        long step = 0;
        if (Method.EMAIL.name().equals(pending[0])) {
            if (!emailedCode(userId, code)) {
                throw new BusinessException(AuthErrorCode.TWO_STEP_CODE_INVALID);
            }
        } else {
            step = Totp.match(encryptor.decrypt((String) pending[1], context(userId)), code, now, (long) pending[3]);
            if (step < 0) {
                throw new BusinessException(AuthErrorCode.TWO_STEP_CODE_INVALID);
            }
        }
        jdbc.sql("update user_two_factor set enabled_at = :now, last_used_step = :step, updated_at = :now where user_id = :u")
                .param("now", Timestamp.from(now)).param("step", step).param("u", userId).update();
        List<String> codes = newRecoveryCodes(userId, now);
        audit.recordAs(userId.toString(), "TWO_STEP_ENABLED", "USER", userId, Map.of());
        return codes;
    }

    /** Turns it off (the caller checked the password and a code), or an admin resets it for a lost phone. */
    @Transactional
    public void disable(UUID userId, String action) {
        int removed = jdbc.sql("delete from user_two_factor where user_id = :u").param("u", userId).update();
        jdbc.sql("delete from two_factor_recovery_codes where user_id = :u").param("u", userId).update();
        jdbc.sql("delete from two_factor_challenges where user_id = :u").param("u", userId).update();
        if (removed > 0) {
            audit.record(action, "USER", userId, Map.of());
        }
    }

    /** Replaces every recovery code with ten new ones (the caller checked the password and a code). */
    @Transactional
    public List<String> renewRecoveryCodes(UUID userId) {
        if (!isOn(userId)) {
            throw new BusinessException(AuthErrorCode.TWO_STEP_NOT_ON);
        }
        jdbc.sql("delete from two_factor_recovery_codes where user_id = :u").param("u", userId).update();
        List<String> codes = newRecoveryCodes(userId, clock.instant());
        audit.recordAs(userId.toString(), "TWO_STEP_RECOVERY_CODES_RENEWED", "USER", userId, Map.of());
        return codes;
    }

    /**
     * Checks a code from the app (each used once) or an unused recovery code (then used up).
     *
     * @return how it was proven, or empty when the code is wrong or two-step sign-in is off
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public Optional<Proof> verify(UUID userId, String code) {
        String given = code == null ? "" : code.strip().toLowerCase().replace(" ", "");
        var row = jdbc.sql("select secret_encrypted, last_used_step, method from user_two_factor where user_id = :u and enabled_at is not null for update")
                .param("u", userId).query((rs, n) -> new Object[]{rs.getString(1), rs.getLong(2), rs.getString(3)}).optional();
        if (row.isEmpty()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        if (given.matches("\\d{" + Totp.DIGITS + "}")) {
            if (Method.EMAIL.name().equals(row.get()[2])) {
                return emailedCode(userId, given) ? Optional.of(Proof.EMAIL_CODE) : Optional.empty();
            }
            long step = Totp.match(encryptor.decrypt((String) row.get()[0], context(userId)), given, now, (long) row.get()[1]);
            if (step < 0) {
                return Optional.empty();
            }
            jdbc.sql("update user_two_factor set last_used_step = :step, updated_at = :now where user_id = :u")
                    .param("step", step).param("now", Timestamp.from(now)).param("u", userId).update();
            return Optional.of(Proof.APP_CODE);
        }
        int used = jdbc.sql("update two_factor_recovery_codes set used_at = :now where user_id = :u and code_hash = :h and used_at is null")
                .param("now", Timestamp.from(now)).param("u", userId).param("h", RefreshTokens.hash(given.replace("-", ""))).update();
        if (used == 0) {
            return Optional.empty();
        }
        audit.recordAs(userId.toString(), "TWO_STEP_RECOVERY_CODE_USED", "USER", userId, Map.of());
        return Optional.of(Proof.RECOVERY_CODE);
    }

    /** After the password: a short-lived token the client sends back with the code. */
    @Transactional
    public String challenge(UUID userId) {
        String token = RefreshTokens.generate();
        Instant now = clock.instant();
        jdbc.sql("""
                        insert into two_factor_challenges (id, user_id, token_hash, expires_at, attempts, created_at)
                        values (:id, :u, :h, :exp, 0, :now)""")
                .param("id", UuidV7.generate()).param("u", userId).param("h", RefreshTokens.hash(token))
                .param("exp", Timestamp.from(now.plus(CHALLENGE_TTL))).param("now", Timestamp.from(now)).update();
        return token;
    }

    /** The user a live challenge belongs to; each wrong code uses up one of its five attempts. */
    @Transactional(noRollbackFor = BusinessException.class)
    public UUID openChallenge(String token) {
        return jdbc.sql("""
                        update two_factor_challenges set attempts = attempts + 1
                        where token_hash = :h and used_at is null and expires_at > :now and attempts < :max returning user_id""")
                .param("h", RefreshTokens.hash(token == null ? "" : token)).param("now", Timestamp.from(clock.instant()))
                .param("max", CHALLENGE_ATTEMPTS).query(UUID.class).optional()
                .orElseThrow(() -> new BusinessException(AuthErrorCode.TWO_STEP_SIGN_IN_EXPIRED));
    }

    @Transactional
    public void closeChallenge(String token) {
        jdbc.sql("update two_factor_challenges set used_at = :now where token_hash = :h")
                .param("now", Timestamp.from(clock.instant())).param("h", RefreshTokens.hash(token)).update();
    }

    /** communication-service checks and uses up the emailed code; a refusal there is a wrong code here. */
    private boolean emailedCode(UUID userId, String code) {
        if (!code.matches("\\d{6}")) {
            return false;
        }
        try {
            codes.verify(new CommunicationCodesClient.VerifyRequest("SIGN_IN", userId, code));
            return true;
        } catch (BusinessException e) {
            if (e.getErrorCode().code().startsWith("CODE_")) {
                return false;
            }
            throw e;
        }
    }

    private List<String> newRecoveryCodes(UUID userId, Instant now) {
        List<String> codes = new ArrayList<>();
        while (codes.size() < RECOVERY_CODES) {
            StringBuilder c = new StringBuilder();
            for (int i = 0; i < 10; i++) {
                c.append(RECOVERY_ALPHABET.charAt(RANDOM.nextInt(RECOVERY_ALPHABET.length())));
            }
            String code = c.substring(0, 5) + "-" + c.substring(5);
            if (!codes.contains(code)) {
                codes.add(code);
                jdbc.sql("insert into two_factor_recovery_codes (id, user_id, code_hash, created_at) values (:id, :u, :h, :now)")
                        .param("id", UuidV7.generate()).param("u", userId).param("h", RefreshTokens.hash(c.toString()))
                        .param("now", Timestamp.from(now)).update();
            }
        }
        return codes;
    }

    private static String context(UUID userId) {
        return "user-two-factor:" + userId;
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
