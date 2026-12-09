package com.multivendor.marketplace.payment.refund;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.payment.PaymentErrorCode;
import com.multivendor.marketplace.payment.attempt.AttemptStatus;
import com.multivendor.marketplace.payment.attempt.BalanceLedger;
import com.multivendor.marketplace.payment.attempt.PaymentAttempt;
import com.multivendor.marketplace.payment.attempt.PaymentAttemptRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Refunds of received payments. The money goes back through the provider's merchant portal (eSewa offers no
 * refund API to merchants); here finance records it with the provider's reference, and a second person
 * approves it. Only an approved refund changes the order's balance, capped at what that payment brought in and
 * at the order's net total (both checked under lock).
 */
@Service
public class RefundService {

    private final RefundRepository refunds;
    private final PaymentAttemptRepository attempts;
    private final BalanceLedger ledger;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public RefundService(RefundRepository refunds, PaymentAttemptRepository attempts, BalanceLedger ledger, AuditTrail audit, Clock clock,
                         PlatformTransactionManager transactionManager) {
        this.refunds = refunds;
        this.attempts = attempts;
        this.ledger = ledger;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public Refund request(UUID attemptId, BigDecimal amount, String reason, String providerReference) {
        UUID actor = CurrentUser.require().id();
        try {
            return tx.execute(s -> {
                PaymentAttempt a = attempts.findById(attemptId).orElseThrow(() -> new BusinessException(PaymentErrorCode.PAYMENT_NOT_FOUND));
                if (a.getStatus() != AttemptStatus.PAID) {
                    throw new BusinessException(PaymentErrorCode.PAYMENT_NOT_RECEIVED);
                }
                if (amount.compareTo(a.getPaidAmount().subtract(refunds.approvedFor(attemptId))) > 0) {
                    throw new BusinessException(PaymentErrorCode.REFUND_EXCEEDS_PAID);
                }
                Refund r = refunds.saveAndFlush(new Refund(a.getOrderId(), attemptId, amount, reason, providerReference, actor));
                audit.record("REFUND_REQUESTED", "REFUND", r.getId(), Map.of("attemptId", attemptId, "amount", amount, "reference", providerReference));
                return r;
            });
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(PaymentErrorCode.REFUND_REFERENCE_TAKEN);
        }
    }

    public Refund approve(UUID refundId, String note) {
        return decide(refundId, Refund.Status.APPROVED, note);
    }

    public Refund reject(UUID refundId, String note) {
        return decide(refundId, Refund.Status.REJECTED, note);
    }

    private Refund decide(UUID refundId, Refund.Status outcome, String note) {
        UUID actor = CurrentUser.require().id();
        return tx.execute(s -> {
            Refund r = refunds.lock(refundId).orElseThrow(() -> new BusinessException(PaymentErrorCode.REFUND_NOT_FOUND));
            if (r.getStatus() != Refund.Status.REQUESTED) {
                throw new BusinessException(PaymentErrorCode.REFUND_ALREADY_DECIDED);
            }
            if (r.getRequestedBy().equals(actor)) {
                throw new BusinessException(PaymentErrorCode.REFUND_SAME_PERSON);
            }
            if (outcome == Refund.Status.APPROVED) {
                // Lock the payment so two approvals for it cannot both pass the cap.
                PaymentAttempt a = attempts.lock(r.getAttemptId()).orElseThrow();
                if (r.getAmount().compareTo(a.getPaidAmount().subtract(refunds.approvedFor(a.getId()))) > 0) {
                    throw new BusinessException(PaymentErrorCode.REFUND_EXCEEDS_PAID);
                }
                ledger.refund(r.getOrderId(), r.getAmount());
            }
            r.decide(outcome, actor, note, clock.instant());
            audit.record(outcome == Refund.Status.APPROVED ? "REFUND_APPROVED" : "REFUND_REJECTED", "REFUND", r.getId(),
                    Map.of("amount", r.getAmount(), "note", note == null ? "" : note));
            return refunds.save(r);
        });
    }

    public List<Refund> forOrder(UUID orderId) {
        return refunds.findByOrderIdOrderByCreatedAtDesc(orderId);
    }
}
