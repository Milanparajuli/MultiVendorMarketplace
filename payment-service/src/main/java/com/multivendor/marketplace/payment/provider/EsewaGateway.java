package com.multivendor.marketplace.payment.provider;

import com.multivendor.marketplace.payment.config.PaymentProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * eSewa ePay v2. The customer's browser posts a signed form to eSewa; eSewa sends the browser back with a
 * signed {@code data} parameter; the status API is the only proof of payment we act on.
 *
 * <p>Signatures are HMAC-SHA256 over {@code name=value} pairs of the signed fields, joined by commas, with the
 * merchant's secret key, base64-encoded.
 */
@Component
public class EsewaGateway {

    private static final Logger log = LoggerFactory.getLogger(EsewaGateway.class);
    static final String SIGNED_FIELDS = "total_amount,transaction_uuid,product_code";
    private static final int MAX_CALLBACK_CHARS = 4096;

    private final PaymentProperties properties;
    private final ProviderHttp http;
    private final ProviderHealth health;
    /** Keeps decimal numbers as written, so a signature is checked against the exact text eSewa signed. */
    private final JsonMapper exact = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    public EsewaGateway(PaymentProperties properties, ProviderHttp http, ProviderHealth health) {
        this.properties = properties;
        this.http = http;
        this.health = health;
    }

    /** The form the browser posts to eSewa (method POST, application/x-www-form-urlencoded). */
    public record Form(String url, Map<String, String> fields) {
    }

    public Form form(Credentials c, UUID reference, BigDecimal amount, String successUrl, String failureUrl) {
        String total = text(amount);
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("amount", total);
        fields.put("tax_amount", "0");
        fields.put("total_amount", total);
        fields.put("transaction_uuid", reference.toString());
        fields.put("product_code", c.merchantCode());
        fields.put("product_service_charge", "0");
        fields.put("product_delivery_charge", "0");
        fields.put("success_url", successUrl);
        fields.put("failure_url", failureUrl);
        fields.put("signed_field_names", SIGNED_FIELDS);
        fields.put("signature", sign(c.secret(), "total_amount=" + total + ",transaction_uuid=" + reference + ",product_code=" + c.merchantCode()));
        return new Form(urls(c).formUrl(), fields);
    }

    /**
     * What eSewa's redirect says, with its signature checked. A valid signature proves the message came from
     * eSewa, not that the money arrived: the status API decides that.
     */
    public record Callback(UUID reference, String status, String productCode, String totalAmount, String transactionCode,
                           boolean signatureValid, JsonNode body) {
    }

    /** @throws IllegalArgumentException if {@code data} is not eSewa's base64 JSON */
    public JsonNode decode(String data) {
        if (data == null || data.isBlank() || data.length() > MAX_CALLBACK_CHARS) {
            throw new IllegalArgumentException("callback data missing or too long");
        }
        try {
            JsonNode body = exact.readTree(new String(Base64.getDecoder().decode(data.trim()), StandardCharsets.UTF_8));
            if (body == null || !body.isObject()) {
                throw new IllegalArgumentException("callback data is not a JSON object");
            }
            return body;
        } catch (JacksonException ex) {
            throw new IllegalArgumentException("callback data is not JSON", ex);
        }
    }

    public static UUID reference(JsonNode body) {
        try {
            return UUID.fromString(body.path("transaction_uuid").asString(""));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public Callback verify(Credentials c, JsonNode body) {
        String signedNames = body.path("signed_field_names").asString("");
        boolean valid = false;
        // The signed fields must at least cover the ones that identify the payment.
        if (signedNames.contains("transaction_uuid") && signedNames.contains("total_amount") && signedNames.contains("status")
                && signedNames.contains("product_code") && signedNames.length() <= 300) {
            StringBuilder message = new StringBuilder();
            for (String name : signedNames.split(",")) {
                JsonNode value = body.get(name.trim());
                if (value == null || value.isNull() || value.isContainer()) {
                    message = null;
                    break;
                }
                if (!message.isEmpty()) {
                    message.append(',');
                }
                message.append(name.trim()).append('=').append(value.asString());
            }
            String presented = body.path("signature").asString("");
            valid = message != null && MessageDigest.isEqual(sign(c.secret(), message.toString()).getBytes(StandardCharsets.UTF_8),
                    presented.getBytes(StandardCharsets.UTF_8));
        }
        return new Callback(reference(body), body.path("status").asString(null), body.path("product_code").asString(null),
                body.path("total_amount").asString(null), body.path("transaction_code").asString(null), valid, body);
    }

    /** Asks eSewa's status API. Never concludes "failed" from an error: those raise {@link ProviderUnavailableException}. */
    public ProviderCheck status(Credentials c, UUID reference, BigDecimal amount) {
        health.ensureAvailable(PaymentProvider.ESEWA, c.environment());
        ProviderHttp.Reply reply;
        try {
            reply = http.client().get()
                    .uri(urls(c).statusUrl() + "?product_code={p}&total_amount={a}&transaction_uuid={u}", c.merchantCode(), text(amount), reference)
                    .exchange((req, res) -> new ProviderHttp.Reply(res.getStatusCode().value(),
                            new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8)), true);
        } catch (RuntimeException ex) {
            health.failed(PaymentProvider.ESEWA, c.environment());
            throw new ProviderUnavailableException("eSewa status check failed: " + ex.getClass().getSimpleName(), ex);
        }
        if (reply.status() >= 500 || reply.status() == 429) {
            health.failed(PaymentProvider.ESEWA, c.environment());
            throw new ProviderUnavailableException("eSewa status check answered " + reply.status());
        }
        JsonNode body;
        try {
            body = exact.readTree(reply.body());
        } catch (JacksonException ex) {
            health.failed(PaymentProvider.ESEWA, c.environment());
            throw new ProviderUnavailableException("eSewa status answer is not JSON");
        }
        health.succeeded(PaymentProvider.ESEWA, c.environment());
        String status = body.path("status").asString("");
        if (!reply.ok() || status.isEmpty()) {
            // eSewa answered but with no status we understand (e.g. a validation error): nothing to conclude.
            log.warn("eSewa status check for {} answered {} without a status", reference, reply.status());
            throw new ProviderUnavailableException("eSewa status answer without status (" + reply.status() + ")");
        }
        // The answer must be about this payment.
        if (!reference.toString().equals(body.path("transaction_uuid").asString(""))
                || !c.merchantCode().equals(body.path("product_code").asString(""))) {
            log.warn("eSewa status answer for {} names another payment", reference);
            throw new ProviderUnavailableException("eSewa status answer names another payment");
        }
        String refId = body.path("ref_id").isNull() ? null : body.path("ref_id").asString(null);
        BigDecimal paid = amount(body.get("total_amount"));
        return switch (status) {
            case "COMPLETE" -> refId == null || paid == null ? new ProviderCheck(ProviderCheck.Outcome.AMBIGUOUS, null, null, status)
                    : new ProviderCheck(ProviderCheck.Outcome.PAID, paid, refId, status);
            case "FULL_REFUND", "PARTIAL_REFUND" -> refId == null || paid == null
                    ? new ProviderCheck(ProviderCheck.Outcome.AMBIGUOUS, null, null, status)
                    : new ProviderCheck(ProviderCheck.Outcome.REFUNDED, paid, refId, status);
            case "PENDING" -> ProviderCheck.of(ProviderCheck.Outcome.PENDING, status);
            case "NOT_FOUND" -> ProviderCheck.of(ProviderCheck.Outcome.NOT_FOUND, status);
            case "CANCELED" -> ProviderCheck.of(ProviderCheck.Outcome.CANCELLED, status);
            // AMBIGUOUS, and anything new eSewa may add: unknown is never failure.
            default -> ProviderCheck.of(ProviderCheck.Outcome.AMBIGUOUS, status);
        };
    }

    private PaymentProperties.EsewaUrls urls(Credentials c) {
        return c.environment() == ProviderEnvironment.LIVE ? properties.esewa().live() : properties.esewa().test();
    }

    /** The amount as eSewa receives it: rupees, no trailing zeros ("8500", "8500.5"). */
    static String text(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.UNNECESSARY).stripTrailingZeros().toPlainString();
    }

    static BigDecimal amount(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            BigDecimal value = new BigDecimal(node.asString().replace(",", "").trim());
            return value.signum() > 0 ? value.setScale(2, RoundingMode.HALF_UP) : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    static String sign(String secret, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", ex);
        }
    }
}
