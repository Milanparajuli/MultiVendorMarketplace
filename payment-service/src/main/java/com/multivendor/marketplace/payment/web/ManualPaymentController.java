package com.multivendor.marketplace.payment.web;

import com.multivendor.marketplace.payment.idempotency.IdempotencyStore;
import com.multivendor.marketplace.payment.manual.Instructions;
import com.multivendor.marketplace.payment.manual.ManualPayments;
import com.multivendor.marketplace.payment.web.dto.ManualPaymentDtos.InstructionsResponse;
import com.multivendor.marketplace.payment.web.dto.ManualPaymentDtos.ManualPaymentResponse;
import com.multivendor.marketplace.payment.web.dto.ManualPaymentDtos.ReportRequest;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Paying by bank transfer or QR. The customer pays outside the app using the marketplace's account or QR
 * ({@code GET /instructions}), then reports it here with the bank's reference. Staff check it against the
 * statement; only then is it counted. While it is checked the order and its stock wait
 * ({@code ORDER_VERIFICATION_WINDOW}, 48 hours by default).
 */
@RestController
@RequestMapping("/api/v1/payments/manual")
@PreAuthorize("hasRole('CUSTOMER')")
@Validated
public class ManualPaymentController {

    private final ManualPayments payments;
    private final Instructions instructions;
    private final IdempotencyStore idempotency;
    private final com.multivendor.marketplace.payment.qr.QrCodes qrCodes;

    public ManualPaymentController(ManualPayments payments, Instructions instructions, IdempotencyStore idempotency,
                                   com.multivendor.marketplace.payment.qr.QrCodes qrCodes) {
        this.qrCodes = qrCodes;
        this.payments = payments;
        this.instructions = instructions;
        this.idempotency = idempotency;
    }

    /**
     * Where to pay: the bank account and/or the QR codes to scan (any one; say which in the report), for the methods
     * this marketplace offers. Put the order number in the remarks.
     */
    @GetMapping("/instructions")
    public ApiResponse<List<InstructionsResponse>> instructions() {
        List<com.multivendor.marketplace.payment.qr.QrCodes.QrCode> codes = qrCodes.active();
        return ApiResponse.ok(instructions.offered().stream().map(p -> InstructionsResponse.from(p, codes)).toList(), "Payment instructions loaded.");
    }

    /**
     * Report a transfer or QR payment for your order (paid with that method at checkout). It shows as SUBMITTED
     * until staff check it. The same reference cannot be reported twice; at most 3 reports wait per order.
     * Idempotency-Key required. Plan feature PAYMENT_BANK_TRANSFER / PAYMENT_FONEPAY.
     */
    @PostMapping
    public ResponseEntity<ApiResponse<ManualPaymentResponse>> report(
            @Parameter(in = ParameterIn.HEADER, required = true, description = "A new random value per report; reuse it only to retry the same request.")
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody ReportRequest body) {
        var result = idempotency.run(CurrentUser.require().id(), key, "manual-payment.report", body, ManualPaymentResponse.class,
                () -> new IdempotencyStore.Result<>(HttpStatus.CREATED.value(), ManualPaymentResponse.from(payments.report(body.toReport())),
                        "Payment reported. We will confirm it once it reaches our account.", false));
        return ResponseEntity.status(result.status()).header("Idempotent-Replayed", String.valueOf(result.replayed()))
                .body(ApiResponse.ok(result.data(), result.message()));
    }

    /** Your reports for one of your orders, newest first, with what staff decided. */
    @GetMapping
    public ApiResponse<List<ManualPaymentResponse>> mine(@RequestParam UUID orderId) {
        return ApiResponse.ok(payments.mine(orderId).stream().map(ManualPaymentResponse::from).toList(), "Payments loaded.");
    }
}
