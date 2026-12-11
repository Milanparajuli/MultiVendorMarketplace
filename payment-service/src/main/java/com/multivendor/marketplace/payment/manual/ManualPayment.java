package com.multivendor.marketplace.payment.manual;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A payment made outside any provider's API. Changes the order's balance only once someone else verifies it. */
@Entity
@Table(name = "manual_payments")
public class ManualPayment extends BaseEntity {

    public enum Status { SUBMITTED, VERIFIED, REJECTED }

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;
    @Column(name = "order_number", nullable = false, updatable = false)
    private String orderNumber;
    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;
    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, updatable = false)
    private ManualMethod method;
    @Column(name = "claimed_amount", nullable = false, updatable = false)
    private BigDecimal claimedAmount;
    @Column(name = "reference", nullable = false, updatable = false)
    private String reference;
    @Column(name = "reference_key", nullable = false, updatable = false)
    private String referenceKey;
    @Column(name = "paid_at", nullable = false, updatable = false)
    private Instant paidAt;
    @Column(name = "payer_name", updatable = false)
    private String payerName;
    @Column(name = "proof_url", updatable = false)
    private String proofUrl;
    @Column(name = "note", updatable = false)
    private String note;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status;
    @Column(name = "recorded_by", nullable = false, updatable = false)
    private UUID recordedBy;
    @Column(name = "recorded_by_staff", nullable = false, updatable = false)
    private boolean recordedByStaff;
    @Column(name = "verified_amount")
    private BigDecimal verifiedAmount;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decision_note")
    private String decisionNote;
    @Column(name = "decided_at")
    private Instant decidedAt;
    @Column(name = "qr_code_id", updatable = false)
    private UUID qrCodeId;
    @Column(name = "qr_code_name", updatable = false)
    private String qrCodeName;

    protected ManualPayment() {
    }

    public ManualPayment(UUID orderId, String orderNumber, UUID customerId, ManualMethod method, BigDecimal claimedAmount, String reference,
                         Instant paidAt, String payerName, String proofUrl, String note, UUID recordedBy, boolean recordedByStaff) {
        this.orderId = orderId;
        this.orderNumber = orderNumber;
        this.customerId = customerId;
        this.method = method;
        this.claimedAmount = claimedAmount;
        this.reference = reference;
        this.referenceKey = referenceKey(reference);
        this.paidAt = paidAt;
        this.payerName = payerName;
        this.proofUrl = proofUrl;
        this.note = note;
        this.recordedBy = recordedBy;
        this.recordedByStaff = recordedByStaff;
        this.status = Status.SUBMITTED;
    }

    /** "ft 2026/123-45" and "FT202612345" are the same reference: case, spaces and punctuation do not count. */
    public static String referenceKey(String reference) {
        return reference.toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    /** Whether {@code person} may verify or reject it: not whoever recorded it, not the customer who paid. */
    public boolean mayBeDecidedBy(UUID person) {
        return !person.equals(recordedBy) && !person.equals(customerId);
    }

    void verify(BigDecimal amount, UUID by, String decisionNote, Instant at) {
        this.status = Status.VERIFIED;
        this.verifiedAmount = amount;
        this.decidedBy = by;
        this.decisionNote = decisionNote;
        this.decidedAt = at;
    }

    void reject(UUID by, String reason, Instant at) {
        this.status = Status.REJECTED;
        this.decidedBy = by;
        this.decisionNote = reason;
        this.decidedAt = at;
    }

    public UUID getOrderId() { return orderId; }
    public String getOrderNumber() { return orderNumber; }
    public UUID getCustomerId() { return customerId; }
    public ManualMethod getMethod() { return method; }
    public BigDecimal getClaimedAmount() { return claimedAmount; }
    public String getReference() { return reference; }
    public Instant getPaidAt() { return paidAt; }
    public String getPayerName() { return payerName; }
    public String getProofUrl() { return proofUrl; }
    public String getNote() { return note; }
    public Status getStatus() { return status; }
    public UUID getRecordedBy() { return recordedBy; }
    public boolean isRecordedByStaff() { return recordedByStaff; }
    public BigDecimal getVerifiedAmount() { return verifiedAmount; }
    public UUID getDecidedBy() { return decidedBy; }
    public String getDecisionNote() { return decisionNote; }
    public Instant getDecidedAt() { return decidedAt; }

    /** Which of the marketplace's QR codes the customer scanned; set once, before saving. */
    void paidTo(UUID codeId, String codeName) {
        this.qrCodeId = codeId;
        this.qrCodeName = codeName;
    }

    public UUID getQrCodeId() {
        return qrCodeId;
    }

    public String getQrCodeName() {
        return qrCodeName;
    }
}
