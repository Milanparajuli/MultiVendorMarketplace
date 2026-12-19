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
 * Refunds of received payments. When an order costs less than what was received, a DUE refund appears. The money
 * goes back through the provider's merchant portal or the bank (no refund API is called); finance records it with
 * the reference, and a second person approves it. Only an approved refund changes the order's balance, capped at what that payment brought in and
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
    public Refund request(UUID paymentId, BigDecimal amount, String reason, String providerReference, String paidFrom) {
        UUID actor = CurrentUser.require().id();
        try {
            return tx.execute(s -> {
                Received paid = received(paymentId, false);
                if (amount.compareTo(paid.amount().subtract(refunds.approvedFor(paymentId))) > 0) {
                    throw new BusinessException(PaymentErrorCode.REFUND_EXCEEDS_PAID);
                }
                Refund r = new Refund(paid.orderId(), paymentId, paid.manual(), amount, reason, providerReference, actor);
                r.recordedWith(paid.orderNumber(), source(paid.channel(), paidFrom));
                takeFromDue(paid.orderId(), amount);
                r = refunds.saveAndFlush(r);
                audit.record("REFUND_REQUESTED", "REFUND", r.getId(), Map.of("paymentId", paymentId, "amount", amount, "reference", providerReference));
                return r;
            });
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(PaymentErrorCode.REFUND_REFERENCE_TAKEN);
        }
    }

    /** Records that a DUE refund's money has been sent. */
    public Refund sent(UUID refundId, String providerReference, String paidFrom) {
        UUID actor = CurrentUser.require().id();
        try {
            return tx.execute(s -> {
                Refund r = refunds.lock(refundId).orElseThrow(() -> new BusinessException(PaymentErrorCode.REFUND_NOT_FOUND));
                if (r.getStatus() != Refund.Status.DUE) {
                    throw new BusinessException(PaymentErrorCode.REFUND_ALREADY_DECIDED);
                }
                r.sent(providerReference, source(received(r.getPaymentId(), false).channel(), paidFrom), actor);
                audit.record("REFUND_REQUESTED", "REFUND", r.getId(),
                        Map.of("paymentId", r.getPaymentId(), "amount", r.getAmount(), "reference", providerReference));
                return refunds.saveAndFlush(r);
            });
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(PaymentErrorCode.REFUND_REFERENCE_TAKEN);
        }
    }

    /**
     * The order now costs {@code totalPayable}: whatever was received above that, and is neither refunded nor already
     * listed, becomes DUE. Repeating or reordering calls adds nothing twice.
     */
    public void due(UUID orderId, BigDecimal totalPayable, String reason) {
        tx.executeWithoutResult(s -> {
            List<UUID> payments = new java.util.ArrayList<>();
            attempts.findByOrderIdOrderByCreatedAtDesc(orderId).stream().filter(a -> a.getStatus() == AttemptStatus.PAID).forEach(a -> payments.add(a.getId()));
            manualPayments.findByOrderId(orderId).stream()
                    .filter(m -> m.getStatus() == com.multivendor.marketplace.payment.manual.ManualPayment.Status.VERIFIED)
                    .forEach(m -> payments.add(m.getId()));
            payments.sort(null);
            // Lock first, then add up: a refund recorded at the same time waits or is counted.
            List<Received> locked = payments.stream().map(id -> received(id, true)).toList();
            BigDecimal owed = totalPayable.negate();
            for (int i = 0; i < payments.size(); i++) {
                owed = owed.add(locked.get(i).amount().subtract(refunds.approvedFor(payments.get(i))).subtract(refunds.openFor(payments.get(i))));
            }
            for (int i = 0; i < payments.size() && owed.signum() > 0; i++) {
                Received paid = locked.get(i);
                BigDecimal room = paid.amount().subtract(refunds.approvedFor(payments.get(i))).subtract(refunds.openFor(payments.get(i)));
                BigDecimal amount = owed.min(room);
                if (amount.signum() <= 0) {
                    continue;
                }
                Refund r = refunds.saveAndFlush(Refund.due(orderId, paid.orderNumber(), payments.get(i), paid.manual(), amount,
                        reason.length() > 300 ? reason.substring(0, 300) : reason));
                audit.record("REFUND_DUE", "REFUND", r.getId(), Map.of("paymentId", payments.get(i), "amount", amount));
                owed = owed.subtract(amount);
            }
        });
    }

    /** A refund recorded by hand covers what was listed as due, so the same money is not listed twice. */
    private void takeFromDue(UUID orderId, BigDecimal amount) {
        BigDecimal left = amount;
        for (Refund due : refunds.findByOrderIdOrderByCreatedAtDesc(orderId)) {
            if (due.getStatus() != Refund.Status.DUE || left.signum() <= 0) {
                continue;
            }
            if (due.getAmount().compareTo(left) <= 0) {
                left = left.subtract(due.getAmount());
                refunds.delete(due);
            } else {
                due.reduce(left);
                left = BigDecimal.ZERO;
            }
        }
    }

    /** Where the money left from. Cash collected on delivery cannot go back through the riders. */
    private static String source(String channel, String paidFrom) {
        if (paidFrom == null && "CASH_ON_DELIVERY".equals(channel)) {
            throw new BusinessException(PaymentErrorCode.REFUND_SOURCE_REQUIRED);
        }
        return paidFrom;
    }

    /** Owed but not sent yet, oldest first. */
    public List<Refund> due() {
        return refunds.findTop200ByStatusOrderByCreatedAt(Refund.Status.DUE);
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
                ledger.refund(r.getOrderId(), r.getAmount(), new BalanceLedger.Movement(r.getId(), paid.orderNumber(),
                        r.getPaidFrom() == null ? paid.channel() : r.getPaidFrom(),
                        r.getProviderReference(), clock.instant(), paid.customerId()));
            }
            r.decide(outcome, actor, note, clock.instant());
            if (outcome == Refund.Status.REJECTED && r.isAutomatic()) {
                // The record was wrong, the money is still owed.
                Received paid = received(r.getPaymentId(), false);
                refunds.save(Refund.due(r.getOrderId(), paid.orderNumber(), r.getPaymentId(), paid.manual(), r.getAmount(), r.getReason()));
            }
            audit.record(outcome == Refund.Status.APPROVED ? "REFUND_APPROVED" : "REFUND_REJECTED", "REFUND", r.getId(),
                    Map.of("amount", r.getAmount(), "note", note == null ? "" : note));
            return refunds.save(r);
        });
    }

    public List<Refund> forOrder(UUID orderId) {
        return refunds.findByOrderIdOrderByCreatedAtDesc(orderId);
    }
}
