package com.multivendor.marketplace.payment.web;

import com.multivendor.marketplace.payment.idempotency.IdempotencyStore;
import com.multivendor.marketplace.payment.manual.Instructions;
import com.multivendor.marketplace.payment.manual.ManualMethod;
import com.multivendor.marketplace.payment.manual.ManualPayment;
import com.multivendor.marketplace.payment.manual.ManualPayments;
import com.multivendor.marketplace.payment.query.PaymentQueryMapper;
import com.multivendor.marketplace.payment.web.dto.ManualPaymentDtos.InstructionsRequest;
import com.multivendor.marketplace.payment.web.dto.ManualPaymentDtos.InstructionsResponse;
import com.multivendor.marketplace.payment.web.dto.ManualPaymentDtos.ManualPaymentResponse;
import com.multivendor.marketplace.payment.web.dto.ManualPaymentDtos.RejectRequest;
import com.multivendor.marketplace.payment.web.dto.ManualPaymentDtos.ReportRequest;
import com.multivendor.marketplace.payment.web.dto.ManualPaymentDtos.VerifyRequest;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.persistence.Cursors;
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
 * Bank transfers, QR payments and cash on delivery: where customers pay (ADMIN), and checking what they
 * report or what couriers collected (FINANCE or ADMIN). Nothing counts until a second person verifies it, and
 * nobody verifies a payment they recorded or made. Works on any plan: cash on delivery needs no online payments.
 */
@RestController
@RequestMapping("/api/v1/admin/payments")
@Validated
public class AdminManualPaymentController {

    private final ManualPayments payments;
    private final Instructions instructions;
    private final PaymentQueryMapper queries;
    private final IdempotencyStore idempotency;
    private final com.multivendor.marketplace.payment.qr.QrCodes qrCodes;

    public AdminManualPaymentController(ManualPayments payments, Instructions instructions, PaymentQueryMapper queries, IdempotencyStore idempotency,
                                        com.multivendor.marketplace.payment.qr.QrCodes qrCodes) {
        this.qrCodes = qrCodes;
        this.payments = payments;
        this.instructions = instructions;
        this.queries = queries;
        this.idempotency = idempotency;
    }

    /** The bank account and QR customers are shown. ADMIN. */
    @GetMapping("/instructions")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<List<InstructionsResponse>> instructions() {
        return ApiResponse.ok(instructions.all().stream().map(p -> InstructionsResponse.from(p, qrCodes.all())).toList(), "Payment instructions loaded.");
    }

    /**
     * Set where customers pay by {@code BANK_TRANSFER} (bank, account name and number) or {@code QR} (the name on
     * the account and a note; the codes themselves are under /qr-codes). Customers see it only while the plan offers the method. ADMIN.
     */
    @PutMapping("/instructions/{method}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<InstructionsResponse> saveInstructions(@PathVariable ManualMethod method, @Valid @RequestBody InstructionsRequest body) {
        return ApiResponse.ok(InstructionsResponse.from(instructions.save(method, body.toDetails()), qrCodes.all()), "Payment instructions saved.");
    }

    /** Stop offering the method. Payments already reported are still checked. ADMIN. */
    @DeleteMapping("/instructions/{method}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> removeInstructions(@PathVariable ManualMethod method) {
        instructions.remove(method);
        return ApiResponse.ok("Payment method removed.");
    }

    /** Transfers, QR payments and cash, newest first; {@code status=SUBMITTED} is what is waiting to be checked. FINANCE or ADMIN. */
    @GetMapping("/manual")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<CursorPage<PaymentQueryMapper.ManualRow>> list(@RequestParam(required = false) ManualPayment.Status status,
                                                                      @RequestParam(required = false) ManualMethod method,
                                                                      @RequestParam(required = false) UUID orderId,
                                                                      @RequestParam(required = false) String cursor,
                                                                      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        Cursors.Position after = Cursors.decode(cursor);
        List<PaymentQueryMapper.ManualRow> rows = queries.manualPayments(status == null ? null : status.name(), method == null ? null : method.name(),
                orderId, after == null ? null : after.at(), after == null ? null : after.id(), size + 1);
        boolean more = rows.size() > size;
        List<PaymentQueryMapper.ManualRow> page = more ? rows.subList(0, size) : rows;
        String next = more ? Cursors.encode(page.getLast().createdAt(), page.getLast().id()) : null;
        return ApiResponse.ok(new CursorPage<>(page, next, more), "Payments loaded.");
    }

    @GetMapping("/manual/{id}")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<ManualPaymentResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(ManualPaymentResponse.from(payments.get(id)), "Payment loaded.");
    }

    /**
     * Record money that reached the marketplace: cash a courier collected ({@code CASH_ON_DELIVERY}, reference =
     * receipt number), or a transfer seen on the statement. Another person verifies it. Idempotency-Key required.
     * FINANCE or ADMIN.
     */
    @PostMapping("/manual")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ResponseEntity<ApiResponse<ManualPaymentResponse>> record(
            @Parameter(in = ParameterIn.HEADER, required = true, description = "A new random value per payment; reuse it only to retry the same request.")
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody ReportRequest body) {
        var result = idempotency.run(CurrentUser.require().id(), key, "manual-payment.record", body, ManualPaymentResponse.class,
                () -> new IdempotencyStore.Result<>(HttpStatus.CREATED.value(), ManualPaymentResponse.from(payments.record(body.toReport())),
                        "Payment recorded. Another person must verify it.", false));
        return ResponseEntity.status(result.status()).header("Idempotent-Replayed", String.valueOf(result.replayed()))
                .body(ApiResponse.ok(result.data(), result.message()));
    }

    /** It arrived: credit what the statement or the cash shows (may differ from what was reported). Not by whoever recorded it. FINANCE or ADMIN. */
    @PostMapping("/manual/{id}/verify")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<ManualPaymentResponse> verify(@PathVariable UUID id, @Valid @RequestBody VerifyRequest body) {
        return ApiResponse.ok(ManualPaymentResponse.from(payments.verify(id, body.amount(), body.note())), "Payment verified and credited.");
    }

    /** It did not arrive: nothing is credited; the reason is shown to the customer. FINANCE or ADMIN. */
    @PostMapping("/manual/{id}/reject")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<ManualPaymentResponse> reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest body) {
        return ApiResponse.ok(ManualPaymentResponse.from(payments.reject(id, body.reason().strip())), "Payment rejected.");
    }
}
