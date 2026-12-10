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
    private final com.multivendor.marketplace.payment.manual.ManualPaymentRepository manualPayments;
    private final BalanceLedger ledger;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public RefundService(RefundRepository refunds, PaymentAttemptRepository attempts,
                         com.multivendor.marketplace.payment.manual.ManualPaymentRepository manualPayments, BalanceLedger ledger, AuditTrail audit,
                         Clock clock, PlatformTransactionManager transactionManager) {
        this.refunds = refunds;
        this.attempts = attempts;
        this.manualPayments = manualPayments;
        this.ledger = ledger;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** What a payment brought in, whichever kind it is; read under a row lock when {@code lock}. */
    private record Received(UUID orderId, BigDecimal amount, boolean manual, String orderNumber, String channel, UUID customerId) {
    }

    private Received received(UUID paymentId, boolean lock) {
        var attempt = lock ? attempts.lock(paymentId) : attempts.findById(paymentId);
        if (attempt.isPresent()) {
            PaymentAttempt a = attempt.get();
            if (a.getStatus() != AttemptStatus.PAID) {
                throw new BusinessException(PaymentErrorCode.PAYMENT_NOT_RECEIVED);
            }
            return new Received(a.getOrderId(), a.getPaidAmount(), false, a.getOrderNumber(), a.getProvider().name(), a.getCustomerId());
        }
        var m = (lock ? manualPayments.lock(paymentId) : manualPayments.findById(paymentId))
                .orElseThrow(() -> new BusinessException(PaymentErrorCode.PAYMENT_NOT_FOUND));
        if (m.getStatus() != com.multivendor.marketplace.payment.manual.ManualPayment.Status.VERIFIED) {
            throw new BusinessException(PaymentErrorCode.PAYMENT_NOT_RECEIVED);
        }
        return new Received(m.getOrderId(), m.getVerifiedAmount(), true, m.getOrderNumber(), m.getMethod().name(), m.getCustomerId());
    }

    /** @param paymentId an eSewa / Khalti payment or a verified manual payment (bank transfer, QR, cash) */
    public Refund request(UUID paymentId, BigDecimal amount, String reason, String providerReference) {
        UUID actor = CurrentUser.require().id();
        try {
            return tx.execute(s -> {
                Received paid = received(paymentId, false);
                if (amount.compareTo(paid.amount().subtract(refunds.approvedFor(paymentId))) > 0) {
                    throw new BusinessException(PaymentErrorCode.REFUND_EXCEEDS_PAID);
                }
                Refund r = refunds.saveAndFlush(new Refund(paid.orderId(), paymentId, paid.manual(), amount, reason, providerReference, actor));
                audit.record("REFUND_REQUESTED", "REFUND", r.getId(), Map.of("paymentId", paymentId, "amount", amount, "reference", providerReference));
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
                Received paid = received(r.getPaymentId(), true);
                if (r.getAmount().compareTo(paid.amount().subtract(refunds.approvedFor(r.getPaymentId()))) > 0) {
                    throw new BusinessException(PaymentErrorCode.REFUND_EXCEEDS_PAID);
                }
                ledger.refund(r.getOrderId(), r.getAmount(), new BalanceLedger.Movement(r.getId(), paid.orderNumber(), paid.channel(),
                        r.getProviderReference(), clock.instant(), paid.customerId()));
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
