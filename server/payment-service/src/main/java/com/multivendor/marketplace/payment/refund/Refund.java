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

    public enum Status { REQUESTED, APPROVED, REJECTED }

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;
    @Column(name = "attempt_id", nullable = false, updatable = false)
    private UUID attemptId;
    @Column(name = "amount", nullable = false, updatable = false)
    private BigDecimal amount;
    @Column(name = "reason", nullable = false, updatable = false)
    private String reason;
    @Column(name = "provider_reference", nullable = false, updatable = false)
    private String providerReference;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status;
    @Column(name = "requested_by", nullable = false, updatable = false)
    private UUID requestedBy;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decision_note")
    private String decisionNote;
    @Column(name = "decided_at")
    private Instant decidedAt;

    protected Refund() {
    }

    public Refund(UUID orderId, UUID attemptId, BigDecimal amount, String reason, String providerReference, UUID requestedBy) {
        this.orderId = orderId;
        this.attemptId = attemptId;
        this.amount = amount;
        this.reason = reason;
        this.providerReference = providerReference;
        this.requestedBy = requestedBy;
        this.status = Status.REQUESTED;
    }

    void decide(Status outcome, UUID by, String note, Instant at) {
        this.status = outcome;
        this.decidedBy = by;
        this.decisionNote = note;
        this.decidedAt = at;
    }

    public UUID getOrderId() { return orderId; }
    public UUID getAttemptId() { return attemptId; }
    public BigDecimal getAmount() { return amount; }
    public String getReason() { return reason; }
    public String getProviderReference() { return providerReference; }
    public Status getStatus() { return status; }
    public UUID getRequestedBy() { return requestedBy; }
    public UUID getDecidedBy() { return decidedBy; }
    public String getDecisionNote() { return decisionNote; }
    public Instant getDecidedAt() { return decidedAt; }
}
