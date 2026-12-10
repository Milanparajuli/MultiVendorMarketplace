package com.multivendor.marketplace.payment.attempt;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.payment.config.PaymentProperties;
import com.multivendor.marketplace.payment.provider.ProviderCheck;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Applies what a provider said about an attempt. Every path (customer return, "check again", the background
 * reconciler, staff) ends here, with the attempt row locked, so concurrent answers are applied one at a time:
 * money is credited exactly once, on the move to PAID.
 *
 * <p>Rules:
 * <ul>
 *   <li>Only the provider's status API makes a payment PAID; unclear answers (pending, ambiguous, no answer)
 *       never close an attempt, they schedule another check with backoff.</li>
 *   <li>A closed attempt that turns out paid is still credited (late success).</li>
 *   <li>A provider transaction already credited to another attempt is never credited again.</li>
 *   <li>Anything surprising (amount differs, refunded at the provider, unclear for days) is flagged for finance.</li>
 * </ul>
 */
@Component
public class Settlement {

    private static final Logger log = LoggerFactory.getLogger(Settlement.class);
    private static final List<Duration> BACKOFF = List.of(Duration.ofMinutes(1), Duration.ofMinutes(2), Duration.ofMinutes(5),
            Duration.ofMinutes(10), Duration.ofMinutes(30), Duration.ofHours(1), Duration.ofHours(3), Duration.ofHours(6));

    public enum Source { START, CALLBACK, VERIFY, RECONCILE, STAFF, SUPERSEDE }

    private final PaymentAttemptRepository attempts;
    private final BalanceLedger ledger;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final PaymentProperties properties;
    private final Clock clock;
    private final TransactionTemplate tx;

    private final com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements;

    public Settlement(PaymentAttemptRepository attempts, BalanceLedger ledger, JdbcClient jdbc, AuditTrail audit, PaymentProperties properties,
                      Clock clock, PlatformTransactionManager transactionManager,
                      com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements) {
        this.entitlements = entitlements;
        this.attempts = attempts;
        this.ledger = ledger;
        this.jdbc = jdbc;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public PaymentAttempt apply(UUID attemptId, ProviderCheck check, Source source) {
        return tx.execute(status -> {
            PaymentAttempt a = attempts.lock(attemptId).orElseThrow();
            Instant now = clock.instant();
            a.checked(now, check.rawStatus(), check.outcome() == ProviderCheck.Outcome.AMBIGUOUS);
            switch (check.outcome()) {
                case PAID, REFUNDED -> received(a, check, source, now);
                case PENDING, AMBIGUOUS -> unclear(a, check, source, now);
                case NOT_FOUND -> notPaidYet(a, check, source, now);
                case EXPIRED -> closed(a, AttemptStatus.EXPIRED, check, source);
                case CANCELLED -> closed(a, AttemptStatus.CANCELLED, check, source);
            }
            return attempts.save(a);
        });
    }

    /** The provider could not be asked: nothing is concluded; ask again later. */
    public PaymentAttempt unreachable(UUID attemptId, String why) {
        return tx.execute(status -> {
            PaymentAttempt a = attempts.lock(attemptId).orElseThrow();
            if (a.getStatus() != AttemptStatus.PAID && a.getNextCheckAt() != null) {
                Instant now = clock.instant();
                a.nextCheck(now.plus(backoff(a.getChecks())));
            }
            if (why != null) {
                a.flag(why);
            }
            return attempts.save(a);
        });
    }

    /** Moves an open attempt aside when the customer starts another; it keeps being watched in case it was paid. */
    public void supersede(UUID attemptId) {
        tx.executeWithoutResult(status -> {
            PaymentAttempt a = attempts.lock(attemptId).orElseThrow();
            if (a.getStatus().open()) {
                history(a, a.moveTo(AttemptStatus.SUPERSEDED), Source.SUPERSEDE, a.getProviderStatus(), "Replaced by a new payment");
                if (a.getNextCheckAt() == null) {
                    a.nextCheck(clock.instant().plus(BACKOFF.getFirst()));
                }
                attempts.save(a);
            }
        });
    }

    /** Closes an attempt that could not be started at the provider (the customer never saw a payment page). */
    public void failed(UUID attemptId, String note, String reviewReason) {
        tx.executeWithoutResult(status -> {
            PaymentAttempt a = attempts.lock(attemptId).orElseThrow();
            if (a.getStatus() == AttemptStatus.INITIATED) {
                history(a, a.moveTo(AttemptStatus.FAILED), Source.START, null, note);
                a.nextCheck(null);
                if (reviewReason != null) {
                    a.flag(reviewReason);
                }
                attempts.save(a);
            }
        });
    }

    private void received(PaymentAttempt a, ProviderCheck check, Source source, Instant now) {
        if (a.getStatus() == AttemptStatus.PAID) {
            if (!check.transactionId().equals(a.getProviderTxnId())) {
                a.flag("The provider now reports transaction " + check.transactionId() + " instead of " + a.getProviderTxnId() + ".");
            }
            refundedAtProvider(a, check);
            return;
        }
        var other = attempts.findByProviderAndProviderTxnIdAndStatus(a.getProvider(), check.transactionId(), AttemptStatus.PAID);
        if (other.isPresent()) {
            // The same money reported for two of our references: credit it once only.
            a.flag("Provider transaction " + check.transactionId() + " is already credited to payment " + other.get().getId() + ".");
            a.nextCheck(null);
            log.warn("Provider transaction {} reported for attempts {} and {}", check.transactionId(), other.get().getId(), a.getId());
            return;
        }
        AttemptStatus previous = a.getStatus();
        a.paid(check.transactionId(), check.amount(), now);
        history(a, previous, source, check.rawStatus(), previous.open() ? "Payment received" : "Payment received after the attempt was closed");
        BalanceLedger.Balance balance = ledger.credit(a.getOrderId(), check.amount(),
                new BalanceLedger.Movement(a.getId(), a.getOrderNumber(), a.getProvider().name(), check.transactionId(), now,
                        a.getCustomerId()));
        if (check.amount().compareTo(a.getAmount()) != 0) {
            a.flag("Received Rs " + check.amount().toPlainString() + " instead of Rs " + a.getAmount().toPlainString() + ".");
        }
        if (!previous.open()) {
            a.flag("Paid after the attempt was " + previous.name().toLowerCase() + "; the order may now be overpaid.");
        }
        refundedAtProvider(a, check);
        audit.recordAs("payment-service", "PAYMENT_RECEIVED", "PAYMENT", a.getId(), Map.of("orderId", a.getOrderId(),
                "provider", a.getProvider().name(), "amount", check.amount(), "providerTransaction", check.transactionId(),
                "orderPaidTotal", balance.verifiedPaid()));
    }

    private static void refundedAtProvider(PaymentAttempt a, ProviderCheck check) {
        if (check.outcome() == ProviderCheck.Outcome.REFUNDED) {
            a.flag("Refunded at the provider (" + check.rawStatus() + "). Record the refund here so the order is updated.");
        }
    }

    private void unclear(PaymentAttempt a, ProviderCheck check, Source source, Instant now) {
        if (a.getStatus() == AttemptStatus.PAID) {
            return;
        }
        if (a.getStatus() == AttemptStatus.INITIATED) {
            history(a, a.moveTo(AttemptStatus.PENDING), source, check.rawStatus(), "The provider has not finished it yet");
        }
        Instant created = a.getCreatedAt();
        if (!now.isBefore(created.plus(properties.giveUpAfter()))) {
            a.flag("Still unclear after " + properties.giveUpAfter().toDays() + " days; automatic checks stopped. Check with the provider.");
            a.nextCheck(null);
            return;
        }
        // The marketplace's own patience (Setting.PAYMENT_REVIEW_AFTER), set by the super-admin.
        java.time.Duration reviewAfter = entitlements.duration(com.multivendor.marketplace.shared.kernel.tenant.Setting.PAYMENT_REVIEW_AFTER);
        if (!now.isBefore(created.plus(reviewAfter))) {
            a.flag("The provider still reports " + check.rawStatus() + " after " + reviewAfter.toHours() + " hours.");
        }
        a.nextCheck(now.plus(backoff(a.getChecks())));
    }

    private void notPaidYet(PaymentAttempt a, ProviderCheck check, Source source, Instant now) {
        if (a.getStatus() == AttemptStatus.PAID) {
            return;
        }
        if (now.isBefore(a.getExpiresAt())) {
            a.nextCheck(min(now.plus(backoff(a.getChecks())), a.getExpiresAt().plusSeconds(60)));
            return;
        }
        if (a.getStatus().open()) {
            history(a, a.moveTo(AttemptStatus.EXPIRED), source, check.rawStatus(), "Not paid in time");
        }
        // A late payment is still possible for a while after expiry: keep looking until watch_until.
        a.nextCheck(now.isBefore(a.getWatchUntil()) ? min(now.plus(backoff(a.getChecks())), a.getWatchUntil()) : null);
    }

    private void closed(PaymentAttempt a, AttemptStatus outcome, ProviderCheck check, Source source) {
        if (a.getStatus() == AttemptStatus.PAID) {
            return;
        }
        if (a.getStatus().open()) {
            history(a, a.moveTo(outcome), source, check.rawStatus(), outcome == AttemptStatus.CANCELLED ? "Cancelled at the provider" : "Expired at the provider");
        }
        a.nextCheck(null);
    }

    static Duration backoff(int checks) {
        return BACKOFF.get(Math.min(Math.max(checks - 1, 0), BACKOFF.size() - 1));
    }

    private static Instant min(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }

    void history(PaymentAttempt a, AttemptStatus from, Source source, String providerStatus, String note) {
        jdbc.sql("""
                insert into payment_attempt_history (id, attempt_id, from_status, to_status, source, provider_status, note, occurred_at)
                values (:id, :a, :f, :t, :s, :p, :n, :at)""")
                .param("id", UuidV7.generate()).param("a", a.getId()).param("f", from == null ? null : from.name())
                .param("t", a.getStatus().name()).param("s", source.name()).param("p", providerStatus).param("n", note)
                .param("at", Timestamp.from(clock.instant())).update();
    }
}
