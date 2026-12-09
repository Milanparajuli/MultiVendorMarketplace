package com.multivendor.marketplace.payment.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.payment.attempt.PaymentService;
import com.multivendor.marketplace.payment.idempotency.IdempotencyStore;
import com.multivendor.marketplace.payment.web.dto.PaymentDtos.EsewaReturnRequest;
import com.multivendor.marketplace.payment.web.dto.PaymentDtos.KhaltiReturnRequest;
import com.multivendor.marketplace.payment.web.dto.PaymentDtos.MethodResponse;
import com.multivendor.marketplace.payment.web.dto.PaymentDtos.PaymentResponse;
import com.multivendor.marketplace.payment.web.dto.PaymentDtos.StartPaymentRequest;
import com.multivendor.marketplace.payment.web.dto.PaymentDtos.StartedPaymentResponse;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Paying an order online with eSewa or Khalti.
 *
 * <p>Flow: {@code POST /api/v1/payments} (with an Idempotency-Key) returns where to send the customer. When the
 * provider sends the customer back, post what it added to the return URL to {@code /esewa/return} or
 * {@code /khalti/return}. The answer is PAID only when the provider's status API confirms it; while
 * {@code confirming} is true, poll {@code GET /api/v1/payments/{id}} (or {@code POST .../verify}). We keep checking
 * in the background, so a customer who closes the tab is still credited.
 */
@RestController
@RequestMapping("/api/v1/payments")
@PreAuthorize("hasRole('CUSTOMER')")
@Validated
public class PaymentController {

    private static final String REPLAYED = "Idempotent-Replayed";

    private final PaymentService payments;
    private final IdempotencyStore idempotency;

    public PaymentController(PaymentService payments, IdempotencyStore idempotency) {
        this.payments = payments;
        this.idempotency = idempotency;
    }

    /** The marketplace's online payment methods. {@code available} is false while a provider is not responding: offer another. */
    @GetMapping("/methods")
    public ApiResponse<List<MethodResponse>> methods() {
        return ApiResponse.ok(payments.methods().stream().map(MethodResponse::from).toList(), "Payment methods loaded.");
    }

    /**
     * Start paying an order (only orders placed with eSewa or Khalti; either may be used, e.g. if one is down).
     * Pays what is left on the order. If a payment is already open for the order it is returned again (same
     * provider) or replaced once the provider confirms it was not paid; otherwise 409 PAYMENT_IN_PROGRESS.
     * Plan features PAYMENTS and PAYMENT_ESEWA / PAYMENT_KHALTI.
     *
     * <p>Idempotency-Key is required: a retry with the same key and body returns the same answer (header
     * Idempotent-Replayed: true) and never starts a second payment.
     */
    @PostMapping
    public ResponseEntity<ApiResponse<StartedPaymentResponse>> start(
            @Parameter(in = ParameterIn.HEADER, required = true, description = "A new random value (e.g. a UUID) per payment attempt; reuse it only to retry the same request.")
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody StartPaymentRequest body) {
        var result = idempotency.run(CurrentUser.require().id(), key, "payment.start", body, StartedPaymentResponse.class,
                () -> new IdempotencyStore.Result<>(HttpStatus.CREATED.value(),
                        StartedPaymentResponse.from(payments.start(body.orderId(), body.provider(), body.returnUrl(), body.cancelUrl())),
                        "Payment started.", false));
        return ResponseEntity.status(result.status()).header(REPLAYED, String.valueOf(result.replayed()))
                .body(ApiResponse.ok(result.data(), result.message()));
    }

    /** eSewa sent the customer back: post its {@code data} parameter. The signature is checked, then eSewa's status API decides. */
    @PostMapping("/esewa/return")
    public ApiResponse<PaymentResponse> esewaReturn(@Valid @RequestBody EsewaReturnRequest body) {
        return answer(PaymentResponse.from(payments.esewaReturned(body.data())));
    }

    /** Khalti sent the customer back: post its {@code pidx} (other parameters are informational). Khalti's lookup API decides. */
    @PostMapping("/khalti/return")
    public ApiResponse<PaymentResponse> khaltiReturn(@Valid @RequestBody KhaltiReturnRequest body) {
        Map<String, String> reported = new HashMap<>();
        reported.put("pidx", body.pidx());
        if (body.status() != null) {
            reported.put("status", body.status());
        }
        if (body.transactionId() != null) {
            reported.put("transactionId", body.transactionId());
        }
        return answer(PaymentResponse.from(payments.khaltiReturned(body.pidx(), reported)));
    }

    /** One payment of yours. */
    @GetMapping("/{paymentId}")
    public ApiResponse<PaymentResponse> get(@PathVariable UUID paymentId) {
        return ApiResponse.ok(PaymentResponse.from(payments.ownAttempt(paymentId)), "Payment loaded.");
    }

    /** Your payments for an order, newest first. */
    @GetMapping
    public ApiResponse<List<PaymentResponse>> forOrder(@RequestParam UUID orderId) {
        return ApiResponse.ok(payments.ownForOrder(orderId).stream().map(PaymentResponse::from).toList(), "Payments loaded.");
    }

    /** Ask the provider again now (at most every few seconds). If it cannot be reached, the payment is unchanged and we keep checking. */
    @PostMapping("/{paymentId}/verify")
    public ApiResponse<PaymentResponse> verify(@PathVariable UUID paymentId) {
        return answer(PaymentResponse.from(payments.verify(paymentId)));
    }

    private static ApiResponse<PaymentResponse> answer(PaymentResponse p) {
        String message = switch (p.status()) {
            case "PAID" -> "Payment received.";
            case "INITIATED", "PENDING" -> "Payment not confirmed yet. We will keep checking.";
            default -> "Payment was not completed.";
        };
        return ApiResponse.ok(p, message);
    }
}
