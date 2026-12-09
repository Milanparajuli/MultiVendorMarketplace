package com.multivendor.marketplace.payment.attempt;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import com.multivendor.marketplace.payment.provider.PaymentProvider;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One attempt to pay an order through a provider; its id is the reference the provider knows it by. */
@Entity
@Table(name = "payment_attempts")
public class PaymentAttempt extends BaseEntity {

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;
    @Column(name = "order_number", nullable = false, updatable = false)
    private String orderNumber;
    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, updatable = false)
    private PaymentProvider provider;
    @Column(name = "credential_id", nullable = false, updatable = false)
    private UUID credentialId;
    @Column(name = "amount", nullable = false, updatable = false)
    private BigDecimal amount;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private AttemptStatus status;
    @Column(name = "provider_reference")
    private String providerReference;
    @Column(name = "provider_txn_id")
    private String providerTxnId;
    @Column(name = "payment_url")
    private String paymentUrl;
    @Column(name = "paid_amount")
    private BigDecimal paidAmount;
    @Column(name = "provider_status")
    private String providerStatus;
    @Column(name = "ambiguous", nullable = false)
    private boolean ambiguous;
    @Column(name = "needs_review", nullable = false)
    private boolean needsReview;
    @Column(name = "review_reason")
    private String reviewReason;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
    @Column(name = "watch_until", nullable = false)
    private Instant watchUntil;
    @Column(name = "next_check_at")
    private Instant nextCheckAt;
    @Column(name = "last_checked_at")
    private Instant lastCheckedAt;
    @Column(name = "checks", nullable = false)
    private int checks;
    @Column(name = "paid_at")
    private Instant paidAt;

    protected PaymentAttempt() {
    }

    public PaymentAttempt(UUID orderId, String orderNumber, UUID customerId, PaymentProvider provider, UUID credentialId, BigDecimal amount,
                          Instant expiresAt, Instant watchUntil, Instant firstCheckAt) {
        this.orderId = orderId;
        this.orderNumber = orderNumber;
        this.customerId = customerId;
        this.provider = provider;
        this.credentialId = credentialId;
        this.amount = amount;
        this.status = AttemptStatus.INITIATED;
        this.expiresAt = expiresAt;
        this.watchUntil = watchUntil;
        this.nextCheckAt = firstCheckAt;
    }

    /** Khalti's pidx and payment page, once Khalti has started the payment. */
    void started(String reference, String url, Instant expiresAt, Instant watchUntil) {
        this.providerReference = reference;
        this.paymentUrl = url;
        this.expiresAt = expiresAt;
        this.watchUntil = watchUntil;
    }

    /** @return the previous status */
    AttemptStatus moveTo(AttemptStatus next) {
        AttemptStatus previous = status;
        status = next;
        return previous;
    }

    void paid(String txnId, BigDecimal paid, Instant at) {
        status = AttemptStatus.PAID;
        providerTxnId = txnId;
        paidAmount = paid;
        paidAt = at;
        nextCheckAt = null;
    }

    void checked(Instant at, String providerStatus, boolean ambiguous) {
        lastCheckedAt = at;
        checks++;
        this.providerStatus = providerStatus;
        this.ambiguous = ambiguous;
    }

    void nextCheck(Instant at) {
        nextCheckAt = at;
    }

    /** Asks finance to look at it; the first reason is kept. */
    void flag(String reason) {
        if (!needsReview) {
            needsReview = true;
            reviewReason = reason.length() > 300 ? reason.substring(0, 300) : reason;
        }
    }

    void reviewed() {
        needsReview = false;
        reviewReason = null;
    }

    public UUID getOrderId() { return orderId; }
    public String getOrderNumber() { return orderNumber; }
    public UUID getCustomerId() { return customerId; }
    public PaymentProvider getProvider() { return provider; }
    public UUID getCredentialId() { return credentialId; }
    public BigDecimal getAmount() { return amount; }
    public AttemptStatus getStatus() { return status; }
    public String getProviderReference() { return providerReference; }
    public String getProviderTxnId() { return providerTxnId; }
    public String getPaymentUrl() { return paymentUrl; }
    public BigDecimal getPaidAmount() { return paidAmount; }
    public String getProviderStatus() { return providerStatus; }
    public boolean isAmbiguous() { return ambiguous; }
    public boolean isNeedsReview() { return needsReview; }
    public String getReviewReason() { return reviewReason; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getWatchUntil() { return watchUntil; }
    public Instant getNextCheckAt() { return nextCheckAt; }
    public Instant getLastCheckedAt() { return lastCheckedAt; }
    public int getChecks() { return checks; }
    public Instant getPaidAt() { return paidAt; }
}
