package com.multivendor.marketplace.payment.web.dto;

import com.multivendor.marketplace.payment.attempt.PaymentAttempt;
import com.multivendor.marketplace.payment.attempt.PaymentService;
import com.multivendor.marketplace.payment.attempt.StaffPayments;
import com.multivendor.marketplace.payment.provider.CredentialStore;
import com.multivendor.marketplace.payment.provider.PaymentProvider;
import com.multivendor.marketplace.payment.provider.ProviderEnvironment;
import com.multivendor.marketplace.payment.refund.Refund;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PaymentDtos {

    private static final String SAFE_TEXT = "^[^<>]*$";

    private PaymentDtos() {
    }

    /**
     * @param returnUrl where the provider sends the customer back (a page of this marketplace's website, https,
     *                  no query: eSewa adds {@code ?data=...}, Khalti adds {@code ?pidx=...})
     * @param cancelUrl where eSewa sends the customer after a failure or cancellation; defaults to returnUrl
     */
    public record StartPaymentRequest(@NotNull UUID orderId, @NotNull PaymentProvider provider,
                                      @NotBlank @Size(max = 300) String returnUrl, @Size(max = 300) String cancelUrl) {
    }

    /**
     * @param status     INITIATED / PENDING: not confirmed yet (we keep checking); PAID: confirmed by the provider;
     *                   FAILED, EXPIRED, CANCELLED, SUPERSEDED: not paid
     * @param confirming true while the outcome is not known yet; show "confirming your payment" and poll
     */
    public record PaymentResponse(UUID id, UUID orderId, String orderNumber, PaymentProvider provider, BigDecimal amount, String status,
                                  boolean confirming, BigDecimal paidAmount, String providerTransactionId, Instant expiresAt,
                                  Instant paidAt, Instant createdAt) {

        public static PaymentResponse from(PaymentAttempt a) {
            return new PaymentResponse(a.getId(), a.getOrderId(), a.getOrderNumber(), a.getProvider(), a.getAmount(), a.getStatus().name(),
                    a.getStatus().open(), a.getPaidAmount(), a.getProviderTxnId(), a.getExpiresAt(), a.getPaidAt(), a.getCreatedAt());
        }
    }

    /**
     * @param method POST: build a form with {@code fields} and submit it to {@code url} (eSewa); GET: open {@code url} (Khalti)
     */
    public record RedirectResponse(String method, String url, Map<String, String> fields) {
    }

    public record StartedPaymentResponse(PaymentResponse payment, RedirectResponse redirect) {

        public static StartedPaymentResponse from(PaymentService.Started s) {
            return new StartedPaymentResponse(PaymentResponse.from(s.attempt()),
                    new RedirectResponse(s.redirect().method(), s.redirect().url(), s.redirect().fields()));
        }
    }

    /** @param data the {@code data} query parameter eSewa added to the return URL, unchanged */
    public record EsewaReturnRequest(@NotBlank @Size(max = 4096) @Pattern(regexp = "^[A-Za-z0-9+/=_-]+$") String data) {
    }

    /** The query parameters Khalti added to the return URL; only {@code pidx} is relied on. */
    public record KhaltiReturnRequest(@NotBlank @Size(max = 100) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String pidx,
                                      @Size(max = 40) @Pattern(regexp = SAFE_TEXT) String status,
                                      @Size(max = 100) @Pattern(regexp = SAFE_TEXT) String transactionId) {
    }

    public record MethodResponse(PaymentProvider provider, String name, boolean available) {
        public static MethodResponse from(PaymentService.Method m) {
            return new MethodResponse(m.provider(), m.name(), m.available());
        }
    }

    // ---- staff ------------------------------------------------------------------------------------------------

    /**
     * @param merchantCode eSewa product code (required for eSewa, ignored for Khalti)
     * @param secretKey    eSewa secret key or Khalti live secret key; stored encrypted and never shown again
     */
    public record CredentialsRequest(@NotNull ProviderEnvironment environment,
                                     @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9_-]*$") String merchantCode,
                                     @NotBlank @Size(min = 8, max = 200) @Pattern(regexp = "^\\S+$", message = "must not contain spaces") String secretKey) {
    }

    public record CredentialsResponse(UUID id, PaymentProvider provider, ProviderEnvironment environment, String merchantCode,
                                      String secretHint, int version, boolean active, Instant createdAt, Instant retiredAt) {
        public static CredentialsResponse from(CredentialStore.Summary s) {
            return new CredentialsResponse(s.id(), s.provider(), s.environment(), s.merchantCode(), s.secretHint(), s.version(), s.active(),
                    s.createdAt(), s.retiredAt());
        }
    }

    public record StaffPaymentResponse(PaymentResponse payment, UUID customerId, String providerStatus, boolean ambiguous, boolean needsReview,
                                       String reviewReason, Instant nextCheckAt, Instant lastCheckedAt, int checks,
                                       List<StaffPayments.HistoryEntry> history) {
        public static StaffPaymentResponse from(PaymentAttempt a, List<StaffPayments.HistoryEntry> history) {
            return new StaffPaymentResponse(PaymentResponse.from(a), a.getCustomerId(), a.getProviderStatus(), a.isAmbiguous(), a.isNeedsReview(),
                    a.getReviewReason(), a.getNextCheckAt(), a.getLastCheckedAt(), a.getChecks(), history);
        }
    }

    public record ReviewedRequest(@NotBlank @Size(min = 5, max = 300) @Pattern(regexp = SAFE_TEXT) String note) {
    }

    /** @param providerReference the refund's reference in the provider's merchant portal */
    public record RefundRequest(@NotNull UUID paymentId,
                                @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
                                @NotBlank @Size(min = 5, max = 300) @Pattern(regexp = SAFE_TEXT) String reason,
                                @NotBlank @Size(max = 100) @Pattern(regexp = "^[A-Za-z0-9_./-]+$") String providerReference,
                                @Pattern(regexp = PAID_FROM) String paidFrom) {
    }

    /** @param paidFrom where the money was sent from; required for cash collected on delivery */
    public record RefundSentRequest(@NotBlank @Size(max = 100) @Pattern(regexp = "^[A-Za-z0-9_./-]+$") String providerReference,
                                    @Pattern(regexp = PAID_FROM) String paidFrom) {
    }

    private static final String PAID_FROM = "^(ESEWA|KHALTI|BANK_TRANSFER|QR)$";

    public record RefundDecisionRequest(@Size(max = 300) @Pattern(regexp = SAFE_TEXT) String note) {
    }

    public record RefundResponse(UUID id, UUID orderId, UUID paymentId, BigDecimal amount, String reason, String providerReference, String status,
                                 UUID requestedBy, UUID decidedBy, String decisionNote, Instant decidedAt, Instant createdAt,
                                 String orderNumber, String paidFrom) {
        public static RefundResponse from(Refund r) {
            return new RefundResponse(r.getId(), r.getOrderId(), r.getPaymentId(), r.getAmount(), r.getReason(), r.getProviderReference(),
                    r.getStatus().name(), r.getRequestedBy(), r.getDecidedBy(), r.getDecisionNote(), r.getDecidedAt(), r.getCreatedAt(),
                    r.getOrderNumber(), r.getPaidFrom());
        }
    }
}
