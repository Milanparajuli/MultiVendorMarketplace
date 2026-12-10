package com.multivendor.marketplace.payment.attempt;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import com.multivendor.marketplace.payment.PaymentErrorCode;
import com.multivendor.marketplace.payment.client.OrderClient;
import com.multivendor.marketplace.payment.config.PaymentProperties;
import com.multivendor.marketplace.payment.provider.CredentialStore;
import com.multivendor.marketplace.payment.provider.Credentials;
import com.multivendor.marketplace.payment.provider.EsewaGateway;
import com.multivendor.marketplace.payment.provider.KhaltiGateway;
import com.multivendor.marketplace.payment.provider.PaymentProvider;
import com.multivendor.marketplace.payment.provider.ProviderCheck;
import com.multivendor.marketplace.payment.provider.ProviderHealth;
import com.multivendor.marketplace.payment.provider.ProviderRejectedException;
import com.multivendor.marketplace.payment.provider.ProviderUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What a customer does: start paying an order, come back from the provider, ask to check again.
 *
 * <p>Double payment is prevented in layers: an Idempotency-Key per request (controller), one open attempt per
 * order (unique index), the amount computed from our own ledger rather than order-service's possibly stale copy,
 * a provider status check before an open attempt is replaced, and one credit per provider transaction.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final Set<String> ONLINE_METHODS = Set.of("ESEWA", "KHALTI");
    private static final Duration MIN_RECHECK = Duration.ofSeconds(5);
    private static final Duration FIRST_CHECK = Duration.ofMinutes(5);
    private static final Duration KHALTI_START_GRACE = Duration.ofMinutes(2);

    private final PaymentAttemptRepository attempts;
    private final ProviderChecks checks;
    private final Settlement settlement;
    private final BalanceLedger ledger;
    private final CredentialStore credentials;
    private final EsewaGateway esewa;
    private final KhaltiGateway khalti;
    private final ProviderHealth health;
    private final OrderClient orders;
    private final TenantEntitlements entitlements;
    private final PaymentProperties properties;
    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Clock clock;
    private final TransactionTemplate tx;

    public PaymentService(PaymentAttemptRepository attempts, ProviderChecks checks, Settlement settlement, BalanceLedger ledger,
                          CredentialStore credentials, EsewaGateway esewa, KhaltiGateway khalti, ProviderHealth health, OrderClient orders,
                          TenantEntitlements entitlements, PaymentProperties properties, JdbcClient jdbc, JsonMapper json, Clock clock,
                          PlatformTransactionManager transactionManager) {
        this.attempts = attempts;
        this.checks = checks;
        this.settlement = settlement;
        this.ledger = ledger;
        this.credentials = credentials;
        this.esewa = esewa;
        this.khalti = khalti;
        this.health = health;
        this.orders = orders;
        this.entitlements = entitlements;
        this.properties = properties;
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** Where to send the customer: a form to post (eSewa) or a page to open (Khalti). */
    public record Redirect(String method, String url, Map<String, String> fields) {
    }

    public record Started(PaymentAttempt attempt, Redirect redirect) {
    }

    public record Method(PaymentProvider provider, String name, boolean available) {
    }

    /** The marketplace's online payment methods; {@code available} is false while a provider is failing. */
    public List<Method> methods() {
        List<Method> out = new ArrayList<>();
        if (!entitlements.has(Feature.PAYMENTS)) {
            return out;
        }
        for (PaymentProvider p : PaymentProvider.values()) {
            if (entitlements.has(p.feature())) {
                credentials.activeSummary(p).ifPresent(c -> out.add(new Method(p, p.displayName(), health.available(p, c.environment()))));
            }
        }
        return out;
    }

    public Started start(UUID orderId, PaymentProvider provider, String returnUrl, String cancelUrl) {
        UUID customer = CurrentUser.require().id();
        entitlements.require(Feature.PAYMENTS);
        entitlements.require(provider.feature());
        URI back = allowedReturn("returnUrl", returnUrl);
        URI cancel = cancelUrl == null || cancelUrl.isBlank() ? back : allowedReturn("cancelUrl", cancelUrl);

        OrderClient.PaymentTerms terms = ApiResponseData.of(orders.paymentTerms(orderId));
        if (!customer.equals(terms.customerId())) {
            throw new BusinessException(PaymentErrorCode.ORDER_NOT_FOUND);
        }
        Instant now = clock.instant();
        if ("CANCELLED".equals(terms.status()) || (terms.paymentDueAt() != null && !now.isBefore(terms.paymentDueAt()))) {
            throw new BusinessException(PaymentErrorCode.ORDER_NOT_PAYABLE);
        }
        if (!ONLINE_METHODS.contains(terms.paymentMethod())) {
            throw new BusinessException(PaymentErrorCode.ONLINE_PAYMENT_NOT_OFFERED);
        }
        Credentials c = credentials.active(provider).orElseThrow(() -> new BusinessException(PaymentErrorCode.PAYMENT_METHOD_UNAVAILABLE));
        if (!health.available(provider, c.environment())) {
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE);
        }

        // An open attempt: reuse it, or replace it only once the provider says it was not paid.
        var open = attempts.findOpen(orderId);
        if (open.isPresent()) {
            PaymentAttempt existing = open.get();
            BigDecimal dueNow = due(terms);
            boolean reusable = existing.getProvider() == provider && existing.getAmount().compareTo(dueNow) == 0
                    && now.isBefore(existing.getExpiresAt()) && existing.getCredentialId().equals(c.id())
                    && (provider == PaymentProvider.ESEWA || existing.getPaymentUrl() != null);
            if (reusable) {
                return new Started(existing, redirect(existing, c, back, cancel));
            }
            replace(existing, now);
        }

        BigDecimal amount = due(terms);
        if (amount.signum() <= 0) {
            throw new BusinessException(PaymentErrorCode.NOTHING_TO_PAY);
        }
        if (provider == PaymentProvider.KHALTI && amount.compareTo(KhaltiGateway.MINIMUM) < 0) {
            throw new BusinessException(PaymentErrorCode.AMOUNT_BELOW_PROVIDER_MINIMUM);
        }
        Duration ttl = provider == PaymentProvider.ESEWA ? properties.esewaAttemptTtl() : KHALTI_START_GRACE;
        PaymentAttempt attempt;
        try {
            attempt = tx.execute(status -> {
                PaymentAttempt a = attempts.saveAndFlush(new PaymentAttempt(terms.orderId(), terms.orderNumber(), customer, provider, c.id(), amount,
                        now.plus(ttl), now.plus(ttl).plus(properties.watchAfterExpiry()), now.plus(provider == PaymentProvider.ESEWA ? FIRST_CHECK : ttl)));
                settlement.history(a, null, Settlement.Source.START, null, "Started for Rs " + amount.toPlainString());
                return a;
            });
        } catch (DataIntegrityViolationException race) {
            // Another request for the same order won the race for the single open attempt.
            throw new BusinessException(PaymentErrorCode.PAYMENT_IN_PROGRESS);
        }
        if (provider == PaymentProvider.KHALTI) {
            attempt = startAtKhalti(attempt, c, back);
        }
        return new Started(attempt, redirect(attempt, c, back, cancel));
    }

    private PaymentAttempt startAtKhalti(PaymentAttempt attempt, Credentials c, URI back) {
        KhaltiGateway.Started started;
        try {
            started = khalti.initiate(c, attempt.getId(), attempt.getAmount(), "Order " + attempt.getOrderNumber(), back.toString(), origin(back));
        } catch (ProviderUnavailableException ex) {
            // Possibly created at Khalti, but its page was never shown to the customer, so it cannot be paid.
            settlement.failed(attempt.getId(), "Khalti did not respond", null);
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE);
        } catch (ProviderRejectedException ex) {
            log.warn("Khalti refused to start payment {} ({})", attempt.getId(), ex.status());
            settlement.failed(attempt.getId(), "Khalti refused to start it (" + ex.status() + ")",
                    "Khalti refused to start a payment (" + ex.status() + "); check the merchant credentials.");
            throw new BusinessException(PaymentErrorCode.PAYMENT_METHOD_UNAVAILABLE);
        }
        Instant now = clock.instant();
        Instant cap = now.plus(properties.khaltiAttemptTtl());
        Instant expires = started.expiresAt() == null || started.expiresAt().isAfter(cap) ? cap : started.expiresAt();
        return tx.execute(status -> {
            PaymentAttempt a = attempts.lock(attempt.getId()).orElseThrow();
            a.started(started.pidx(), started.paymentUrl(), expires, expires.plus(properties.watchAfterExpiry()));
            a.nextCheck(now.plus(FIRST_CHECK));
            return attempts.save(a);
        });
    }

    /** Replaces an open attempt with a new one, but only if it cannot already have been paid. */
    private void replace(PaymentAttempt existing, Instant now) {
        ProviderCheck answer;
        try {
            answer = checks.ask(existing, checks.credentialsOf(existing));
        } catch (ProviderUnavailableException | ProviderRejectedException ex) {
            if (now.isBefore(existing.getExpiresAt())) {
                // We cannot tell whether the customer is paying it right now.
                throw new BusinessException(PaymentErrorCode.PAYMENT_IN_PROGRESS);
            }
            // Past its time: replace it, and keep checking it in the background in case it was paid.
            settlement.supersede(existing.getId());
            return;
        }
        PaymentAttempt after = settlement.apply(existing.getId(), answer, Settlement.Source.SUPERSEDE);
        switch (answer.outcome()) {
            case PAID, REFUNDED -> throw new BusinessException(PaymentErrorCode.PAYMENT_ALREADY_RECEIVED);
            case PENDING, AMBIGUOUS -> throw new BusinessException(PaymentErrorCode.PAYMENT_IN_PROGRESS);
            default -> {
                if (after.getStatus().open()) {
                    settlement.supersede(existing.getId());
                }
            }
        }
    }

    /** What is left to pay according to our own ledger (order-service's copy may not have caught up yet). */
    private BigDecimal due(OrderClient.PaymentTerms terms) {
        BigDecimal net = ledger.current(terms.orderId()).net();
        return terms.totalPayable().subtract(net).max(BigDecimal.ZERO).setScale(2);
    }

    private Redirect redirect(PaymentAttempt a, Credentials c, URI back, URI cancel) {
        if (a.getProvider() == PaymentProvider.ESEWA) {
            EsewaGateway.Form form = esewa.form(c, a.getId(), a.getAmount(), back.toString(), cancel.toString());
            return new Redirect("POST", form.url(), form.fields());
        }
        return new Redirect("GET", a.getPaymentUrl(), Map.of());
    }

    // ---- coming back from the provider ------------------------------------------------------------------------

    /**
     * eSewa sent the customer back with signed {@code data}. The signature is checked and the callback recorded;
     * then eSewa's status API decides. A bad signature is refused and logged as a security event.
     */
    public PaymentAttempt esewaReturned(String data) {
        UUID customer = CurrentUser.require().id();
        JsonNode body;
        try {
            body = esewa.decode(data);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(PaymentErrorCode.PAYMENT_CALLBACK_INVALID);
        }
        UUID reference = EsewaGateway.reference(body);
        PaymentAttempt a = reference == null ? null : attempts.findById(reference).filter(x -> x.getProvider() == PaymentProvider.ESEWA).orElse(null);
        if (a == null || !a.getCustomerId().equals(customer)) {
            recordCallback(PaymentProvider.ESEWA, null, null, body.path("status").asString(null), body, customer);
            throw new BusinessException(PaymentErrorCode.PAYMENT_NOT_FOUND);
        }
        EsewaGateway.Callback callback = esewa.verify(checks.credentialsOf(a), body);
        recordCallback(PaymentProvider.ESEWA, a.getId(), callback.signatureValid(), callback.status(), body, customer);
        if (!callback.signatureValid()) {
            log.warn("SECURITY eSewa callback with an invalid signature for payment {} from user {}", a.getId(), customer);
            throw new BusinessException(PaymentErrorCode.PAYMENT_CALLBACK_INVALID);
        }
        return recheck(a, Settlement.Source.CALLBACK);
    }

    /** Khalti sent the customer back; its parameters are not signed, so only the pidx is used, to look it up. */
    public PaymentAttempt khaltiReturned(String pidx, Map<String, String> reported) {
        UUID customer = CurrentUser.require().id();
        PaymentAttempt a = attempts.findByProviderAndProviderReference(PaymentProvider.KHALTI, pidx)
                .filter(x -> x.getCustomerId().equals(customer)).orElse(null);
        recordCallback(PaymentProvider.KHALTI, a == null ? null : a.getId(), null, reported.get("status"), json.valueToTree(reported), customer);
        if (a == null) {
            throw new BusinessException(PaymentErrorCode.PAYMENT_NOT_FOUND);
        }
        return recheck(a, Settlement.Source.CALLBACK);
    }

    /** "Check again": asks the provider now, unless it was asked a moment ago. */
    public PaymentAttempt verify(UUID attemptId) {
        return recheck(ownAttempt(attemptId), Settlement.Source.VERIFY);
    }

    private PaymentAttempt recheck(PaymentAttempt a, Settlement.Source source) {
        if (a.getStatus() == AttemptStatus.PAID || (a.getLastCheckedAt() != null
                && clock.instant().isBefore(a.getLastCheckedAt().plus(MIN_RECHECK)))) {
            return a;
        }
        return checks.check(a.getId(), source).attempt();
    }

    public PaymentAttempt ownAttempt(UUID attemptId) {
        UUID customer = CurrentUser.require().id();
        return attempts.findById(attemptId).filter(a -> a.getCustomerId().equals(customer))
                .orElseThrow(() -> new BusinessException(PaymentErrorCode.PAYMENT_NOT_FOUND));
    }

    public List<PaymentAttempt> ownForOrder(UUID orderId) {
        UUID customer = CurrentUser.require().id();
        return attempts.findByOrderIdOrderByCreatedAtDesc(orderId).stream().filter(a -> a.getCustomerId().equals(customer)).toList();
    }

    private void recordCallback(PaymentProvider provider, UUID attemptId, Boolean signatureValid, String status, JsonNode body, UUID user) {
        tx.executeWithoutResult(s -> jdbc.sql("""
                insert into provider_callbacks (id, provider, attempt_id, signature_valid, reported_status, body, received_by, received_at)
                values (:id, :p, :a, :v, :s, cast(:b as jsonb), :u, :t)""")
                .param("id", UuidV7.generate()).param("p", provider.name()).param("a", attemptId).param("v", signatureValid)
                .param("s", status == null || status.length() <= 40 ? status : status.substring(0, 40))
                .param("b", json.writeValueAsString(body)).param("u", user).param("t", Timestamp.from(clock.instant())).update());
    }

    // ---- return addresses -------------------------------------------------------------------------------------

    /** Only https (or an explicitly allowed origin such as http://localhost:3000), no query or fragment. */
    private URI allowedReturn(String field, String value) {
        URI uri;
        try {
            uri = value == null ? null : new URI(value.trim());
        } catch (java.net.URISyntaxException ex) {
            uri = null;
        }
        if (uri == null || uri.getHost() == null || uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || value.length() > 300 || !properties.returnOrigins().contains(origin(uri))
                || !("https".equals(uri.getScheme()) || origin(uri).startsWith("http://localhost"))) {
            throw BusinessException.invalidField(field, "AllowedReturnUrl", "must be a page of this marketplace's website, without a query");
        }
        return uri;
    }

    private static String origin(URI uri) {
        return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
    }

    /** Unwraps an internal response; an empty one is an upstream error. */
    static final class ApiResponseData {
        static <T> T of(ApiResponse<T> response) {
            return com.multivendor.marketplace.shared.kernel.client.InternalResponses.data(response);
        }
    }
}
