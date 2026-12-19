package com.multivendor.marketplace.payment.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.persistence.Cursors;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature;
import com.multivendor.marketplace.payment.attempt.AttemptStatus;
import com.multivendor.marketplace.payment.attempt.StaffPayments;
import com.multivendor.marketplace.payment.idempotency.IdempotencyStore;
import com.multivendor.marketplace.payment.provider.CredentialStore;
import com.multivendor.marketplace.payment.provider.PaymentProvider;
import com.multivendor.marketplace.payment.query.PaymentQueryMapper;
import com.multivendor.marketplace.payment.refund.RefundService;
import com.multivendor.marketplace.payment.web.dto.PaymentDtos.CredentialsRequest;
import com.multivendor.marketplace.payment.web.dto.PaymentDtos.CredentialsResponse;
import com.multivendor.marketplace.payment.web.dto.PaymentDtos.RefundDecisionRequest;
import com.multivendor.marketplace.payment.web.dto.PaymentDtos.RefundRequest;
import com.multivendor.marketplace.payment.web.dto.PaymentDtos.RefundResponse;
import com.multivendor.marketplace.payment.web.dto.PaymentDtos.ReviewedRequest;
import com.multivendor.marketplace.payment.web.dto.PaymentDtos.StaffPaymentResponse;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * The marketplace's payment set-up (administrators) and payment follow-up and refunds (finance). Online payments
 * need plan feature PAYMENTS; refunds do not, since cash and transfers may have to be returned on any plan.
 */
@RestController
@RequestMapping("/api/v1/admin/payments")
@Validated
public class AdminPaymentController {

    private final CredentialStore credentials;
    private final StaffPayments staff;
    private final PaymentQueryMapper queries;
    private final RefundService refunds;
    private final IdempotencyStore idempotency;

    public AdminPaymentController(CredentialStore credentials, StaffPayments staff, PaymentQueryMapper queries, RefundService refunds,
                                  IdempotencyStore idempotency) {
        this.credentials = credentials;
        this.staff = staff;
        this.queries = queries;
        this.refunds = refunds;
        this.idempotency = idempotency;
    }

    /** The marketplace's merchant credentials, every version; secrets are never shown, only their last 4 characters. ADMIN. */
    @RequiresFeature(Feature.PAYMENTS)
    @GetMapping("/providers")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<List<CredentialsResponse>> providers() {
        return ApiResponse.ok(credentials.list().stream().map(CredentialsResponse::from).toList(), "Payment providers loaded.");
    }

    /**
     * Save the marketplace's own merchant credentials for a provider (from its eSewa / Khalti merchant account).
     * Replaces the active ones; payments already started keep using the ones they started with. Sandbox (TEST)
     * credentials are refused in production. ADMIN.
     */
    @RequiresFeature(Feature.PAYMENTS)
    @PutMapping("/providers/{provider}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CredentialsResponse> saveProvider(@PathVariable PaymentProvider provider, @Valid @RequestBody CredentialsRequest body) {
        if (provider == PaymentProvider.ESEWA && (body.merchantCode() == null || body.merchantCode().isBlank())) {
            throw com.multivendor.marketplace.shared.kernel.error.BusinessException.invalidField("merchantCode", "NotBlank", "is required for eSewa");
        }
        String merchant = provider == PaymentProvider.ESEWA ? body.merchantCode() : null;
        return ApiResponse.ok(CredentialsResponse.from(credentials.save(provider, body.environment(), merchant, body.secretKey(),
                CurrentUser.require().id())), "Payment provider saved.");
    }

    /** Stop offering a provider. Payments already started with it are still confirmed. ADMIN. */
    @RequiresFeature(Feature.PAYMENTS)
    @DeleteMapping("/providers/{provider}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> disableProvider(@PathVariable PaymentProvider provider) {
        credentials.disable(provider);
        return ApiResponse.ok("Payment provider turned off.");
    }

    /** Payments, newest first; e.g. {@code needsReview=true} for the ones finance must look at. FINANCE or ADMIN. */
    @RequiresFeature(Feature.PAYMENTS)
    @GetMapping
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<CursorPage<PaymentQueryMapper.AttemptRow>> list(@RequestParam(required = false) AttemptStatus status,
                                                                       @RequestParam(required = false) PaymentProvider provider,
                                                                       @RequestParam(required = false) Boolean needsReview,
                                                                       @RequestParam(required = false) UUID orderId,
                                                                       @RequestParam(required = false) String cursor,
                                                                       @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        Cursors.Position after = Cursors.decode(cursor);
        List<PaymentQueryMapper.AttemptRow> rows = queries.attempts(status == null ? null : status.name(), provider == null ? null : provider.name(),
                needsReview, orderId, after == null ? null : after.at(), after == null ? null : after.id(), size + 1);
        boolean more = rows.size() > size;
        List<PaymentQueryMapper.AttemptRow> page = more ? rows.subList(0, size) : rows;
        String next = more ? Cursors.encode(page.getLast().createdAt(), page.getLast().id()) : null;
        return ApiResponse.ok(new CursorPage<>(page, next, more), "Payments loaded.");
    }

    /** One payment with its full history. FINANCE or ADMIN. */
    @RequiresFeature(Feature.PAYMENTS)
    @GetMapping("/{paymentId}")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<StaffPaymentResponse> get(@PathVariable UUID paymentId) {
        return ApiResponse.ok(StaffPaymentResponse.from(staff.get(paymentId), staff.history(paymentId)), "Payment loaded.");
    }

    /** Ask the provider again now, even for a closed payment (a late success is credited). FINANCE or ADMIN. */
    @RequiresFeature(Feature.PAYMENTS)
    @PostMapping("/{paymentId}/recheck")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<StaffPaymentResponse> recheck(@PathVariable UUID paymentId) {
        var checked = staff.recheck(paymentId);
        return ApiResponse.ok(StaffPaymentResponse.from(checked.attempt(), staff.history(paymentId)),
                checked.answered() ? "Payment checked." : "The provider could not be reached. We will keep checking.");
    }

    /** Close the review of a flagged payment, with what was done. FINANCE or ADMIN. */
    @RequiresFeature(Feature.PAYMENTS)
    @PostMapping("/{paymentId}/reviewed")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<StaffPaymentResponse> reviewed(@PathVariable UUID paymentId, @Valid @RequestBody ReviewedRequest body) {
        return ApiResponse.ok(StaffPaymentResponse.from(staff.reviewed(paymentId, body.note().strip()), staff.history(paymentId)), "Review closed.");
    }

    /**
     * Record a refund made in the provider's merchant portal. It changes the order's balance only once another
     * person approves it. Idempotency-Key required. FINANCE or ADMIN.
     */
    @PostMapping("/refunds")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ResponseEntity<ApiResponse<RefundResponse>> requestRefund(
            @Parameter(in = ParameterIn.HEADER, required = true, description = "A new random value per refund; reuse it only to retry the same request.")
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody RefundRequest body) {
        var result = idempotency.run(CurrentUser.require().id(), key, "refund.request", body, RefundResponse.class,
                () -> new IdempotencyStore.Result<>(HttpStatus.CREATED.value(), RefundResponse.from(refunds.request(body.paymentId(), body.amount(),
                        body.reason().strip(), body.providerReference(), body.paidFrom())), "Refund recorded. Another person must approve it.", false));
        return ResponseEntity.status(result.status()).header("Idempotent-Replayed", String.valueOf(result.replayed()))
                .body(ApiResponse.ok(result.data(), result.message()));
    }

    /** Record that a refund listed as due has been sent. Another person then approves it. FINANCE or ADMIN. */
    @PostMapping("/refunds/{refundId}/sent")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<RefundResponse> refundSent(@PathVariable UUID refundId,
                                                  @Valid @RequestBody com.multivendor.marketplace.payment.web.dto.PaymentDtos.RefundSentRequest body) {
        return ApiResponse.ok(RefundResponse.from(refunds.sent(refundId, body.providerReference(), body.paidFrom())),
                "Refund recorded. Another person must approve it.");
    }

    /** Refunds owed and not sent yet, oldest first (at most 200). FINANCE or ADMIN. */
    @GetMapping("/refunds/due")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<List<RefundResponse>> refundsDue() {
        return ApiResponse.ok(refunds.due().stream().map(RefundResponse::from).toList(), "Refunds due loaded.");
    }

    /** Approve a refund someone else recorded; the order's balance changes now. FINANCE or ADMIN. */
    @PostMapping("/refunds/{refundId}/approve")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<RefundResponse> approveRefund(@PathVariable UUID refundId, @Valid @RequestBody(required = false) RefundDecisionRequest body) {
        return ApiResponse.ok(RefundResponse.from(refunds.approve(refundId, body == null ? null : body.note())), "Refund approved.");
    }

    /** Reject a recorded refund. FINANCE or ADMIN. */
    @PostMapping("/refunds/{refundId}/reject")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<RefundResponse> rejectRefund(@PathVariable UUID refundId, @Valid @RequestBody(required = false) RefundDecisionRequest body) {
        return ApiResponse.ok(RefundResponse.from(refunds.reject(refundId, body == null ? null : body.note())), "Refund rejected.");
    }

    /** An order's refunds. FINANCE or ADMIN. */
    @GetMapping("/refunds")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<List<RefundResponse>> refundsFor(@RequestParam UUID orderId) {
        return ApiResponse.ok(refunds.forOrder(orderId).stream().map(RefundResponse::from).toList(), "Refunds loaded.");
    }
}
