package com.multivendor.marketplace.payment.idempotency;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.payment.PaymentErrorCode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * {@code Idempotency-Key} for money-moving requests, per caller and marketplace, kept for 24 hours.
 * <ul>
 *   <li>Same key, same request: the first successful response is returned again (header Idempotent-Replayed).</li>
 *   <li>Same key, different request: 422 IDEMPOTENCY_KEY_REUSED.</li>
 *   <li>Same key while the first is still running: 409 REQUEST_IN_PROGRESS. A claim left by a crashed instance
 *       is taken over after two minutes.</li>
 *   <li>A failed request keeps nothing, so it can be retried with the same key.</li>
 * </ul>
 */
@Component
public class IdempotencyStore {

    private static final Pattern KEY = Pattern.compile("^[A-Za-z0-9_.:-]{8,100}$");
    private static final Duration KEEP = Duration.ofHours(24);
    private static final Duration STALE = Duration.ofMinutes(2);

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Clock clock;
    private final TransactionTemplate tx;

    public IdempotencyStore(JdbcClient jdbc, JsonMapper json, Clock clock, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** A response to send, and whether it is a replay of an earlier one. */
    public record Result<T>(int status, T data, String message, boolean replayed) {
    }

    private record Stored(String operation, String requestHash, String status, Integer responseStatus, String responseBody, Instant createdAt) {
    }

    public <T> Result<T> run(UUID actor, String key, String operation, Object request, Class<T> type, Supplier<Result<T>> work) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw BusinessException.invalidField("Idempotency-Key", "Pattern", "is required: 8 to 100 letters, digits or . _ : -, new for each new request");
        }
        String hash = sha256(operation + "\n" + json.writeValueAsString(request));
        Instant now = clock.instant();
        Result<T> replay = tx.execute(s -> claim(actor, key, operation, hash, type, now));
        if (replay != null) {
            return replay;
        }
        Result<T> result;
        try {
            result = work.get();
        } catch (RuntimeException ex) {
            tx.executeWithoutResult(s -> jdbc.sql("delete from idempotency_keys where actor = :a and idempotency_key = :k and status = 'IN_PROGRESS'")
                    .param("a", actor).param("k", key).update());
            throw ex;
        }
        String body = json.writeValueAsString(Map.of("message", result.message(), "data", result.data()));
        tx.executeWithoutResult(s -> jdbc.sql("""
                update idempotency_keys set status = 'DONE', response_status = :rs, response_body = cast(:b as jsonb)
                where actor = :a and idempotency_key = :k""")
                .param("rs", result.status()).param("b", body).param("a", actor).param("k", key).update());
        return result;
    }

    private <T> Result<T> claim(UUID actor, String key, String operation, String hash, Class<T> type, Instant now) {
        int inserted = jdbc.sql("""
                insert into idempotency_keys (actor, idempotency_key, operation, request_hash, status, created_at, expires_at)
                values (:a, :k, :o, :h, 'IN_PROGRESS', :t, :e) on conflict do nothing""")
                .param("a", actor).param("k", key).param("o", operation).param("h", hash).param("t", Timestamp.from(now))
                .param("e", Timestamp.from(now.plus(KEEP))).update();
        if (inserted == 1) {
            return null;
        }
        Stored stored = jdbc.sql("""
                select operation, request_hash, status, response_status, response_body::text as response_body, created_at
                from idempotency_keys where actor = :a and idempotency_key = :k for update""")
                .param("a", actor).param("k", key).query(Stored.class).single();
        if (!stored.operation().equals(operation) || !stored.requestHash().equals(hash)) {
            throw new BusinessException(PaymentErrorCode.IDEMPOTENCY_KEY_REUSED);
        }
        if ("DONE".equals(stored.status())) {
            JsonNode body = json.readTree(stored.responseBody());
            return new Result<>(stored.responseStatus(), json.treeToValue(body.get("data"), type), body.path("message").asString(), true);
        }
        if (stored.createdAt().isAfter(now.minus(STALE))) {
            throw new BusinessException(PaymentErrorCode.REQUEST_IN_PROGRESS);
        }
        // The first request's instance stopped without finishing: take the claim over.
        jdbc.sql("update idempotency_keys set created_at = :t, expires_at = :e where actor = :a and idempotency_key = :k")
                .param("t", Timestamp.from(now)).param("e", Timestamp.from(now.plus(KEEP))).param("a", actor).param("k", key).update();
        return null;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
