package com.multivendor.marketplace.payment.manual;

import com.multivendor.marketplace.payment.PaymentErrorCode;
import com.multivendor.marketplace.payment.qr.QrCodes;
import com.multivendor.marketplace.payment.attempt.BalanceLedger;
import com.multivendor.marketplace.payment.client.OrderClient;
import com.multivendor.marketplace.payment.client.OrderClient.PaymentTerms;
import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bank transfers and QR payments customers report, and cash staff record. Reported is not received: the order's
 * balance changes only when a second person checks the bank statement, QR app or cash and verifies it.
 *
 * <ul>
 *   <li>A reference (bank, Fonepay trace, receipt number) counts once, ignoring case and punctuation.</li>
 *   <li>The verifier is never whoever recorded the payment, nor the customer who made it.</li>
 *   <li>The verified amount is what actually arrived, which may differ from what was reported.</li>
 *   <li>A customer report keeps the order and its stock waiting (once per order); at most 3 reports wait per order.</li>
 * </ul>
 */
@Service
public class ManualPayments {

    public static final int MAX_WAITING_PER_ORDER = 3;
    /** Clocks differ a little; a payment "made" further in the future than this is a typo. */
    private static final Duration CLOCK_SKEW = Duration.ofMinutes(10);
    private static final Duration OLDEST_PAYMENT = Duration.ofDays(60);

    private final ManualPaymentRepository payments;
    private final QrCodes qrCodes;
    private final PaymentInstructionsRepository instructions;
    private final OrderClient orders;
    private final BalanceLedger ledger;
    private final TenantEntitlements entitlements;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final com.multivendor.marketplace.shared.persistence.event.OutboxPublisher outbox;

    public ManualPayments(ManualPaymentRepository payments, PaymentInstructionsRepository instructions, OrderClient orders, BalanceLedger ledger,
                          TenantEntitlements entitlements, AuditTrail audit, Clock clock, PlatformTransactionManager transactionManager,
                          com.multivendor.marketplace.shared.persistence.event.OutboxPublisher outbox, QrCodes qrCodes) {
        this.outbox = outbox;
        this.qrCodes = qrCodes;
        this.payments = payments;
        this.instructions = instructions;
        this.orders = orders;
        this.ledger = ledger;
        this.entitlements = entitlements;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** What the customer paid, by which method, with which reference. */
    public record Report(UUID orderId, ManualMethod method, BigDecimal amount, String reference, Instant paidAt, String payerName,
                         String proofUrl, String note, UUID qrCodeId) {
    }

    /** The customer reports a bank transfer or QR payment for their own order. */
    public ManualPayment report(Report r) {
        UUID customer = CurrentUser.require().id();
        if (!r.method().customerReported()) {
            throw BusinessException.invalidField("method", "Pattern", "must be BANK_TRANSFER or QR");
        }
        entitlements.require(r.method().feature());
        if (!instructions.existsById(r.method()) || (r.method() == ManualMethod.QR && qrCodes.active().isEmpty())) {
            throw new BusinessException(PaymentErrorCode.METHOD_NOT_SET_UP);
        }
        checkPaidAt(r.paidAt());
        PaymentTerms terms = terms(r.orderId());
        if (!terms.customerId().equals(customer)) {
            throw new BusinessException(PaymentErrorCode.ORDER_NOT_FOUND);
        }
        checkMethod(terms, r.method());
        if ("CANCELLED".equals(terms.status())) {
            throw new BusinessException(PaymentErrorCode.ORDER_NOT_PAYABLE);
        }
        if (terms.balanceDue().signum() <= 0) {
            throw new BusinessException(PaymentErrorCode.NOTHING_TO_PAY);
        }
        if (payments.countByOrderIdAndStatus(r.orderId(), ManualPayment.Status.SUBMITTED) >= MAX_WAITING_PER_ORDER) {
            throw new BusinessException(PaymentErrorCode.TOO_MANY_PAYMENT_REPORTS);
        }
        // Before saving: the order must still be there to wait for (its answers are shown to the customer as is).
        InternalResponses.data(orders.holdForVerification(r.orderId()));
        ManualPayment payment = new ManualPayment(r.orderId(), terms.orderNumber(), customer, r.method(), r.amount(), r.reference(),
                r.paidAt(), r.payerName(), r.proofUrl(), r.note(), customer, false);
        paidTo(payment, r);
        return save(payment);
    }

    /**
     * Staff record money that reached the marketplace: cash collected on delivery, or a transfer seen on the
     * statement before the customer reported it. Another person verifies it. Recorded even for a cancelled
     * order: money received must show up (as a refund due).
     */
    public ManualPayment record(Report r) {
        UUID staff = CurrentUser.require().id();
        checkPaidAt(r.paidAt());
        PaymentTerms terms = terms(r.orderId());
        checkMethod(terms, r.method());
        if (r.method().customerReported() && !"CANCELLED".equals(terms.status()) && terms.balanceDue().signum() > 0) {
            try {
                InternalResponses.data(orders.holdForVerification(r.orderId()));
            } catch (BusinessException ex) {
                // Too late to hold the order; the money is still recorded.
            }
        }
        ManualPayment payment = new ManualPayment(r.orderId(), terms.orderNumber(), terms.customerId(), r.method(), r.amount(),
                r.reference(), r.paidAt(), r.payerName(), r.proofUrl(), r.note(), staff, true);
        paidTo(payment, r);
        return save(payment);
    }

    /** The money arrived: {@code amount} is what the statement or the cash shows, credited to the order now. */
    public ManualPayment verify(UUID id, BigDecimal amount, String note) {
        UUID actor = CurrentUser.require().id();
        return tx.execute(s -> {
            ManualPayment p = decidable(id, actor);
            p.verify(amount, actor, note, clock.instant());
            ledger.credit(p.getOrderId(), amount, new BalanceLedger.Movement(p.getId(), p.getOrderNumber(), p.getMethod().name(),
                    p.getReference(), p.getPaidAt(), p.getCustomerId()));
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("amount", amount);
            details.put("claimed", p.getClaimedAmount());
            details.put("method", p.getMethod().name());
            audit.record("MANUAL_PAYMENT_VERIFIED", "MANUAL_PAYMENT", p.getId(), details);
            decided(p, amount, "VERIFIED", null);
            return payments.save(p);
        });
    }

    /** Not found on the statement, wrong amount reported, fake proof…: nothing is credited. The reason is shown to the customer. */
    public ManualPayment reject(UUID id, String reason) {
        UUID actor = CurrentUser.require().id();
        return tx.execute(s -> {
            ManualPayment p = decidable(id, actor);
            p.reject(actor, reason, clock.instant());
            audit.record("MANUAL_PAYMENT_REJECTED", "MANUAL_PAYMENT", p.getId(), Map.of("reason", reason));
            decided(p, p.getClaimedAmount(), "REJECTED", reason);
            return payments.save(p);
        });
    }

    public ManualPayment get(UUID id) {
        return payments.findById(id).orElseThrow(() -> new BusinessException(PaymentErrorCode.PAYMENT_NOT_FOUND));
    }

    /** The customer's own reports for one of their orders. */
    public List<ManualPayment> mine(UUID orderId) {
        return payments.findByOrderIdAndCustomerIdOrderByCreatedAtDesc(orderId, CurrentUser.require().id());
    }

    /** For communication-service: the customer hears whether their payment was found. */
    private void decided(ManualPayment p, BigDecimal amount, String status, String reason) {
        outbox.publish(DECIDED, p.getId(), new Decided(p.getId(), p.getOrderId(), p.getOrderNumber(), p.getCustomerId(), amount, status, reason));
    }

    public static final String DECIDED = "payment.manual-payment-decided";

    public record Decided(UUID paymentId, UUID orderId, String orderNumber, UUID customerId, BigDecimal amount, String status, String reason) {
    }

    private ManualPayment decidable(UUID id, UUID actor) {
        ManualPayment p = payments.lock(id).orElseThrow(() -> new BusinessException(PaymentErrorCode.PAYMENT_NOT_FOUND));
        if (p.getStatus() != ManualPayment.Status.SUBMITTED) {
            throw new BusinessException(PaymentErrorCode.PAYMENT_ALREADY_DECIDED);
        }
        if (!p.mayBeDecidedBy(actor)) {
            throw new BusinessException(PaymentErrorCode.VERIFY_SAME_PERSON);
        }
        return p;
    }

    private ManualPayment save(ManualPayment p) {
        try {
            return tx.execute(s -> {
                ManualPayment saved = payments.saveAndFlush(p);
                audit.record(p.isRecordedByStaff() ? "MANUAL_PAYMENT_RECORDED" : "MANUAL_PAYMENT_REPORTED", "MANUAL_PAYMENT", saved.getId(),
                        Map.of("orderId", p.getOrderId(), "method", p.getMethod().name(), "amount", p.getClaimedAmount(), "reference", p.getReference()));
                return saved;
            });
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(PaymentErrorCode.PAYMENT_REFERENCE_TAKEN);
        }
    }

    private PaymentTerms terms(UUID orderId) {
        try {
            return InternalResponses.data(orders.paymentTerms(orderId));
        } catch (BusinessException ex) {
            if (ex.getErrorCode().httpStatus().value() == 404) {
                throw new BusinessException(PaymentErrorCode.ORDER_NOT_FOUND);
            }
            throw ex;
        }
    }

    private static void checkMethod(PaymentTerms terms, ManualMethod method) {
        if (!method.name().equals(terms.paymentMethod())) {
            throw new BusinessException(PaymentErrorCode.WRONG_PAYMENT_METHOD);
        }
    }

    private void checkPaidAt(Instant paidAt) {
        Instant now = clock.instant();
        if (paidAt.isAfter(now.plus(CLOCK_SKEW)) || paidAt.isBefore(now.minus(OLDEST_PAYMENT))) {
            throw BusinessException.invalidField("paidAt", "PastOrPresent", "must be when the payment was made, within the last 60 days");
        }
    }

    /** For QR: the code scanned must be one customers can use now; its name is kept with the payment. */
    private void paidTo(ManualPayment payment, Report r) {
        if (r.method() != ManualMethod.QR || r.qrCodeId() == null) {
            return;
        }
        var code = qrCodes.activeCode(r.qrCodeId()).orElseThrow(() -> new BusinessException(PaymentErrorCode.QR_CODE_NOT_FOUND));
        payment.paidTo(code.id(), code.name());
    }
}
