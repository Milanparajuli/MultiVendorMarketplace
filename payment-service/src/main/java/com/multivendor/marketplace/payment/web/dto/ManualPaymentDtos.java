package com.multivendor.marketplace.payment.web.dto;

import com.multivendor.marketplace.payment.qr.QrCodes;
import com.multivendor.marketplace.payment.manual.Instructions;
import com.multivendor.marketplace.payment.manual.ManualMethod;
import com.multivendor.marketplace.payment.manual.ManualPayment;
import com.multivendor.marketplace.payment.manual.ManualPayments;
import com.multivendor.marketplace.payment.manual.PaymentInstructions;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ManualPaymentDtos {

    private ManualPaymentDtos() {
    }

    static final String SAFE_TEXT = "^[^<>]*$";
    /** Bank, Fonepay and receipt references: letters, digits and a few separators. */
    static final String REFERENCE = "^[A-Za-z0-9][A-Za-z0-9 _./#:-]{2,99}$";
    static final String HTTPS_URL = "^https://[^\\s<>\"]{4,490}$";

    /**
     * A payment made outside eSewa / Khalti.
     *
     * @param method    BANK_TRANSFER or QR for customers; staff may also record CASH_ON_DELIVERY
     * @param amount    what was paid, in rupees
     * @param reference the bank transaction reference, the QR app's trace id, or the cash receipt number
     * @param paidAt    when it was paid
     * @param proofUrl  optional https link to a screenshot or receipt (uploaded elsewhere)
     * @param qrCodeId  for QR: which of the marketplace's QR codes was scanned
     */
    public record ReportRequest(@NotNull UUID orderId, @NotNull ManualMethod method,
                                @NotNull @DecimalMin("1.00") @DecimalMax("10000000.00") @Digits(integer = 10, fraction = 2) BigDecimal amount,
                                @NotBlank @Pattern(regexp = REFERENCE) String reference,
                                @NotNull Instant paidAt,
                                @Size(max = 100) @Pattern(regexp = SAFE_TEXT) String payerName,
                                @Size(max = 500) @Pattern(regexp = HTTPS_URL) String proofUrl,
                                @Size(max = 300) @Pattern(regexp = SAFE_TEXT) String note,
                                UUID qrCodeId) {
        public ManualPayments.Report toReport() {
            return new ManualPayments.Report(orderId, method, amount, reference.strip(), paidAt, trim(payerName), proofUrl, trim(note), qrCodeId);
        }
    }

    /** @param amount what actually arrived (the statement, the QR app, the cash counted), which may differ from what was reported */
    public record VerifyRequest(@NotNull @DecimalMin("0.01") @DecimalMax("10000000.00") @Digits(integer = 10, fraction = 2) BigDecimal amount,
                                @Size(max = 300) @Pattern(regexp = SAFE_TEXT) String note) {
    }

    /** @param reason shown to the customer, e.g. "No transfer with this reference reached our account." */
    public record RejectRequest(@NotBlank @Size(min = 5, max = 300) @Pattern(regexp = SAFE_TEXT) String reason) {
    }

    public record InstructionsRequest(@NotBlank @Size(max = 100) @Pattern(regexp = SAFE_TEXT) String accountName,
                                      @Size(max = 100) @Pattern(regexp = SAFE_TEXT) String bankName,
                                      @Size(max = 40) @Pattern(regexp = "^[0-9A-Za-z -]+$") String accountNumber,
                                      @Size(max = 100) @Pattern(regexp = SAFE_TEXT) String branch,
                                      @Size(max = 500) @Pattern(regexp = HTTPS_URL) String qrImageUrl,
                                      @Size(max = 500) @Pattern(regexp = SAFE_TEXT) String note) {
        public Instructions.Details toDetails() {
            return new Instructions.Details(accountName.strip(), trim(bankName), trim(accountNumber), trim(branch), qrImageUrl, trim(note));
        }
    }

    /**
     * Where to pay: the bank account, or the QR codes to scan (any one of them). Put the order number in the remarks.
     * qrImageUrl: no longer used (see qrCodes).
     */
    public record InstructionsResponse(ManualMethod method, String accountName, String bankName, String accountNumber, String branch,
                                       @Deprecated String qrImageUrl, String note, Instant updatedAt, List<QrCodeResponse> qrCodes) {
        public static InstructionsResponse from(PaymentInstructions p, List<QrCodes.QrCode> codes) {
            return new InstructionsResponse(p.getMethod(), p.getAccountName(), p.getBankName(), p.getAccountNumber(), p.getBranch(),
                    p.getQrImageUrl(), p.getNote(), p.getUpdatedAt(),
                    p.getMethod() == ManualMethod.QR ? codes.stream().map(QrCodeResponse::from).toList() : List.of());
        }
    }

    /**
     * One of the marketplace's QR codes. uploaded: the picture is at {@code GET /api/v1/payments/qr-codes/{id}/image}
     * (add {@code ?v=<updatedAt>} so a new picture is not cached); otherwise imageUrl links to it.
     */
    public record QrCodeResponse(UUID id, String name, boolean uploaded, String imageUrl, boolean active, int position, Instant updatedAt) {
        public static QrCodeResponse from(QrCodes.QrCode c) {
            return new QrCodeResponse(c.id(), c.name(), c.uploaded(), c.imageUrl(), c.active(), c.position(), c.updatedAt());
        }
    }

    /** Rename, switch on or off, or move a QR code; leave a field out to keep it. */
    public record QrCodeChange(@Size(min = 2, max = 60) @Pattern(regexp = SAFE_TEXT) String name, Boolean active,
                               @jakarta.validation.constraints.Min(0) @jakarta.validation.constraints.Max(99) Integer position) {
    }

    /** A reported or recorded payment. {@code status}: SUBMITTED (being checked), VERIFIED (counted) or REJECTED (see decisionNote). */
    public record ManualPaymentResponse(UUID id, UUID orderId, String orderNumber, ManualMethod method, BigDecimal claimedAmount,
                                        String reference, Instant paidAt, String payerName, String proofUrl, String note, String status,
                                        BigDecimal verifiedAmount, String decisionNote, Instant decidedAt, boolean recordedByStaff,
                                        Instant createdAt, String qrCodeName) {
        public static ManualPaymentResponse from(ManualPayment p) {
            return new ManualPaymentResponse(p.getId(), p.getOrderId(), p.getOrderNumber(), p.getMethod(), p.getClaimedAmount(), p.getReference(),
                    p.getPaidAt(), p.getPayerName(), p.getProofUrl(), p.getNote(), p.getStatus().name(), p.getVerifiedAmount(),
                    p.getDecisionNote(), p.getDecidedAt(), p.isRecordedByStaff(), p.getCreatedAt(), p.getQrCodeName());
        }
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
