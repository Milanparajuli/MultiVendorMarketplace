package com.multivendor.marketplace.payment.attempt;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.payment.PaymentErrorCode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Finance's tools for payments that need a person: ask the provider again (any attempt, even closed), close a review. */
@Service
public class StaffPayments {

    private final PaymentAttemptRepository attempts;
    private final ProviderChecks checks;
    private final AuditTrail audit;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    public StaffPayments(PaymentAttemptRepository attempts, ProviderChecks checks, AuditTrail audit, JdbcClient jdbc,
                         PlatformTransactionManager transactionManager) {
        this.attempts = attempts;
        this.checks = checks;
        this.audit = audit;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public record HistoryEntry(String fromStatus, String toStatus, String source, String providerStatus, String note, Instant occurredAt) {
    }

    public PaymentAttempt get(UUID id) {
        return attempts.findById(id).orElseThrow(() -> new BusinessException(PaymentErrorCode.PAYMENT_NOT_FOUND));
    }

    public List<HistoryEntry> history(UUID id) {
        return jdbc.sql("""
                select from_status, to_status, source, provider_status, note, occurred_at from payment_attempt_history
                where attempt_id = :id order by occurred_at, id""").param("id", id).query(HistoryEntry.class).list();
    }

    /** Asks the provider now, e.g. after confirming with its support that a late payment went through. */
    public ProviderChecks.Checked recheck(UUID id) {
        get(id);
        audit.record("PAYMENT_RECHECKED", "PAYMENT", id, Map.of());
        return checks.check(id, Settlement.Source.STAFF);
    }

    public PaymentAttempt reviewed(UUID id, String note) {
        return tx.execute(s -> {
            PaymentAttempt a = attempts.lock(id).orElseThrow(() -> new BusinessException(PaymentErrorCode.PAYMENT_NOT_FOUND));
            if (a.isNeedsReview()) {
                audit.record("PAYMENT_REVIEWED", "PAYMENT", id, Map.of("reason", a.getReviewReason(), "note", note));
                a.reviewed();
            }
            return attempts.save(a);
        });
    }
}
