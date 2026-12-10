package com.multivendor.marketplace.payment.provider;

import com.multivendor.marketplace.payment.config.PaymentProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Khalti ePayment (KPG-2). We start a payment server to server and get a {@code pidx} and a payment page URL;
 * Khalti sends the browser back with query parameters that are not signed, so only the lookup API counts.
 * Amounts are in paisa.
 */
@Component
public class KhaltiGateway {

    private static final Logger log = LoggerFactory.getLogger(KhaltiGateway.class);
    /** Khalti refuses less than Rs 10. */
    public static final BigDecimal MINIMUM = new BigDecimal("10.00");

    private final PaymentProperties properties;
    private final ProviderHttp http;
    private final ProviderHealth health;
    private final JsonMapper json;

    public KhaltiGateway(PaymentProperties properties, ProviderHttp http, ProviderHealth health, JsonMapper json) {
        this.properties = properties;
        this.http = http;
        this.health = health;
        this.json = json;
    }

    public record Started(String pidx, String paymentUrl, Instant expiresAt) {
    }

    /**
     * Starts a payment. Not retried: a timeout may or may not have created one at Khalti, but the customer never
     * received its URL, so it cannot be paid; the caller abandons it and the customer may start again.
     */
    public Started initiate(Credentials c, UUID reference, BigDecimal amount, String orderName, String returnUrl, String websiteUrl) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("return_url", returnUrl);
        body.put("website_url", websiteUrl);
        body.put("amount", paisa(amount));
        body.put("purchase_order_id", reference.toString());
        body.put("purchase_order_name", orderName);
        ProviderHttp.Reply reply = post(c, "epayment/initiate/", body);
        if (!reply.ok()) {
            throw new ProviderRejectedException(reply.status(), "Khalti refused to start the payment (" + reply.status() + ")");
        }
        JsonNode answer = parse(c, reply);
        String pidx = answer.path("pidx").asString("");
        String url = answer.path("payment_url").asString("");
        if (pidx.isEmpty() || pidx.length() > 100 || !url.startsWith("https://")) {
            throw new ProviderUnavailableException("Khalti start answer is incomplete");
        }
        Instant expires = null;
        try {
            expires = OffsetDateTime.parse(answer.path("expires_at").asString("")).toInstant();
        } catch (DateTimeParseException ignored) {
            // the default expiry applies
        }
        return new Started(pidx, url, expires);
    }

    /** Asks Khalti's lookup API about {@code pidx}. Unknown answers are AMBIGUOUS, never failure. */
    public ProviderCheck lookup(Credentials c, String pidx) {
        ProviderHttp.Reply reply = post(c, "epayment/lookup/", Map.of("pidx", pidx));
        if (reply.status() == 404) {
            return ProviderCheck.of(ProviderCheck.Outcome.NOT_FOUND, "Not found");
        }
        JsonNode answer;
        try {
            answer = json.readTree(reply.body());
        } catch (JacksonException ex) {
            throw new ProviderUnavailableException("Khalti lookup answer is not JSON (" + reply.status() + ")");
        }
        String status = answer.path("status").asString("");
        if (status.isEmpty()) {
            if (reply.status() == 401 || reply.status() == 403) {
                throw new ProviderRejectedException(reply.status(), "Khalti refused the merchant key");
            }
            throw new ProviderUnavailableException("Khalti lookup answer without status (" + reply.status() + ")");
        }
        if (!pidx.equals(answer.path("pidx").asString(pidx))) {
            log.warn("Khalti lookup for {} names another payment", pidx);
            throw new ProviderUnavailableException("Khalti lookup answer names another payment");
        }
        String txn = answer.path("transaction_id").isNull() ? null : answer.path("transaction_id").asString(null);
        BigDecimal paid = rupees(answer.get("total_amount"));
        return switch (status) {
            case "Completed" -> txn == null || paid == null ? ProviderCheck.of(ProviderCheck.Outcome.AMBIGUOUS, status)
                    : new ProviderCheck(ProviderCheck.Outcome.PAID, paid, txn, status);
            case "Refunded", "Partially Refunded" -> txn == null || paid == null ? ProviderCheck.of(ProviderCheck.Outcome.AMBIGUOUS, status)
                    : new ProviderCheck(ProviderCheck.Outcome.REFUNDED, paid, txn, status);
            case "Pending" -> ProviderCheck.of(ProviderCheck.Outcome.PENDING, status);
            // Opened but not paid yet: like eSewa's NOT_FOUND, it becomes EXPIRED once its time is over.
            case "Initiated" -> ProviderCheck.of(ProviderCheck.Outcome.NOT_FOUND, status);
            case "Expired" -> ProviderCheck.of(ProviderCheck.Outcome.EXPIRED, status);
            case "User canceled" -> ProviderCheck.of(ProviderCheck.Outcome.CANCELLED, status);
            default -> ProviderCheck.of(ProviderCheck.Outcome.AMBIGUOUS, status);
        };
    }

    private ProviderHttp.Reply post(Credentials c, String path, Object body) {
        health.ensureAvailable(PaymentProvider.KHALTI, c.environment());
        ProviderHttp.Reply reply;
        try {
            reply = http.client().post()
                    .uri(baseUrl(c) + path)
                    .header("Authorization", "Key " + c.secret())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json.writeValueAsString(body))
                    .exchange((req, res) -> new ProviderHttp.Reply(res.getStatusCode().value(),
                            new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8)), true);
        } catch (RuntimeException ex) {
            health.failed(PaymentProvider.KHALTI, c.environment());
            throw new ProviderUnavailableException("Khalti call failed: " + ex.getClass().getSimpleName(), ex);
        }
        if (reply.status() >= 500 || reply.status() == 429) {
            health.failed(PaymentProvider.KHALTI, c.environment());
            throw new ProviderUnavailableException("Khalti answered " + reply.status());
        }
        health.succeeded(PaymentProvider.KHALTI, c.environment());
        return reply;
    }

    private JsonNode parse(Credentials c, ProviderHttp.Reply reply) {
        try {
            return json.readTree(reply.body());
        } catch (JacksonException ex) {
            throw new ProviderUnavailableException("Khalti answer is not JSON");
        }
    }

    private String baseUrl(Credentials c) {
        return c.environment() == ProviderEnvironment.LIVE ? properties.khalti().live().baseUrl() : properties.khalti().test().baseUrl();
    }

    static long paisa(BigDecimal rupees) {
        return rupees.setScale(2, RoundingMode.UNNECESSARY).movePointRight(2).longValueExact();
    }

    static BigDecimal rupees(JsonNode paisa) {
        if (paisa == null || !paisa.isNumber() || paisa.asLong() <= 0) {
            return null;
        }
        return BigDecimal.valueOf(paisa.asLong()).movePointLeft(2).setScale(2, RoundingMode.UNNECESSARY);
    }
}
