package com.multivendor.marketplace.payment.refund;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Money returned to a customer for a received payment: recorded by one person, approved by another. */
@Entity
@Table(name = "refunds")
public class Refund extends BaseEntity {

    /** DUE: owed, not sent yet. REQUESTED: sent and recorded, waiting for a second person. */
    public enum Status { DUE, REQUESTED, APPROVED, REJECTED }

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;
    /** The eSewa / Khalti payment refunded, or null for a {@link #manualPaymentId manual} one. */
    @Column(name = "attempt_id", updatable = false)
    private UUID attemptId;
    @Column(name = "manual_payment_id", updatable = false)
    private UUID manualPaymentId;
    @Column(name = "amount", nullable = false)
    private BigDecimal amount;
    @Column(name = "reason", nullable = false, updatable = false)
    private String reason;
    @Column(name = "provider_reference")
    private String providerReference;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status;
    @Column(name = "requested_by")
    private UUID requestedBy;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decision_note")
    private String decisionNote;
    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "order_number", updatable = false)
    private String orderNumber;
    @Column(name = "paid_from")
    private String paidFrom;
    @Column(name = "automatic", nullable = false, updatable = false)
    private boolean automatic;

    protected Refund() {
    }

    /** @param manual whether {@code paymentId} is a manual payment rather than a provider payment */
    public Refund(UUID orderId, UUID paymentId, boolean manual, BigDecimal amount, String reason, String providerReference, UUID requestedBy) {
        this.orderId = orderId;
        this.attemptId = manual ? null : paymentId;
        this.manualPaymentId = manual ? paymentId : null;
        this.amount = amount;
        this.reason = reason;
        this.providerReference = providerReference;
        this.requestedBy = requestedBy;
        this.status = Status.REQUESTED;
    }

    /** Money owed to the customer that nobody has sent yet. */
    static Refund due(UUID orderId, String orderNumber, UUID paymentId, boolean manual, BigDecimal amount, String reason) {
        Refund r = new Refund(orderId, paymentId, manual, amount, reason, null, null);
        r.status = Status.DUE;
        r.orderNumber = orderNumber;
        r.automatic = true;
        return r;
    }

    /** The money has been sent; a second person now approves the record. */
    void sent(String providerReference, String paidFrom, UUID by) {
        this.providerReference = providerReference;
        this.paidFrom = paidFrom;
        this.requestedBy = by;
        this.status = Status.REQUESTED;
    }

    void recordedWith(String orderNumber, String paidFrom) {
        this.orderNumber = orderNumber;
        this.paidFrom = paidFrom;
    }

    void reduce(BigDecimal by) {
        this.amount = amount.subtract(by);
    }

    void decide(Status outcome, UUID by, String note, Instant at) {
        this.status = outcome;
        this.decidedBy = by;
        this.decisionNote = note;
        this.decidedAt = at;
    }

    public UUID getOrderId() { return orderId; }
    public UUID getAttemptId() { return attemptId; }
    public UUID getManualPaymentId() { return manualPaymentId; }
    /** The payment refunded, whichever kind it is. */
    public UUID getPaymentId() { return attemptId != null ? attemptId : manualPaymentId; }
    public BigDecimal getAmount() { return amount; }
    public String getReason() { return reason; }
    public String getProviderReference() { return providerReference; }
    public Status getStatus() { return status; }
    public String getOrderNumber() { return orderNumber; }
    public String getPaidFrom() { return paidFrom; }
    public boolean isAutomatic() { return automatic; }
    public UUID getRequestedBy() { return requestedBy; }
    public UUID getDecidedBy() { return decidedBy; }
    public String getDecisionNote() { return decisionNote; }
    public Instant getDecidedAt() { return decidedAt; }
}
