package com.multivendor.marketplace.payment.web;

import com.multivendor.marketplace.payment.PaymentErrorCode;
import com.multivendor.marketplace.payment.qr.QrCodes;
import com.multivendor.marketplace.payment.web.dto.ManualPaymentDtos.QrCodeChange;
import com.multivendor.marketplace.payment.web.dto.ManualPaymentDtos.QrCodeResponse;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * The QR codes customers can pay to. Several, each with a name ("Fonepay - NIC Asia", "eSewa"), because one may not
 * scan in some apps; customers pick one and say which they used. ADMIN.
 */
@RestController
@RequestMapping("/api/v1/admin/payments/qr-codes")
@PreAuthorize("hasRole('ADMIN')")
@Validated
public class AdminQrCodeController {

    private static final String NAME = "^[\\p{L}\\p{N} .,&()'/-]+$";

    private final QrCodes codes;

    public AdminQrCodeController(QrCodes codes) {
        this.codes = codes;
    }

    /** Every code, switched off ones included, in the order customers see them. */
    @GetMapping
    public ApiResponse<List<QrCodeResponse>> all() {
        return ApiResponse.ok(codes.all().stream().map(QrCodeResponse::from).toList(), "QR codes loaded.");
    }

    /** Upload a new code (multipart: {@code name}, {@code image} as PNG, JPEG or WebP, at most 1 MB). At most 10. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<QrCodeResponse>> add(@RequestParam @NotBlank @Size(min = 2, max = 60) @Pattern(regexp = NAME) String name,
                                                           @RequestPart("image") MultipartFile image) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(QrCodeResponse.from(codes.add(name.strip(), bytes(image))), "QR code added."));
    }

    @PatchMapping("/{id}")
    public ApiResponse<QrCodeResponse> change(@PathVariable UUID id, @Valid @RequestBody QrCodeChange body) {
        return ApiResponse.ok(QrCodeResponse.from(codes.change(id, body.name() == null ? null : body.name().strip(), body.active(), body.position())),
                "QR code saved.");
    }

    /** A new picture for the same code (multipart: {@code image}). */
    @PutMapping(path = "/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<QrCodeResponse> replaceImage(@PathVariable UUID id, @RequestPart("image") MultipartFile image) {
        return ApiResponse.ok(QrCodeResponse.from(codes.replaceImage(id, bytes(image))), "QR picture replaced.");
    }

    /** Customers no longer see it; payments already reported with it keep its name. */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> remove(@PathVariable UUID id) {
        codes.remove(id);
        return ApiResponse.ok(null, "QR code removed.");
    }

    private static byte[] bytes(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > QrCodes.MAX_BYTES) {
            throw new BusinessException(PaymentErrorCode.QR_IMAGE_INVALID);
        }
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new BusinessException(PaymentErrorCode.QR_IMAGE_INVALID);
        }
    }
}
