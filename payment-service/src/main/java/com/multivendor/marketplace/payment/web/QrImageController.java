package com.multivendor.marketplace.payment.web;

import com.multivendor.marketplace.payment.PaymentErrorCode;
import com.multivendor.marketplace.payment.qr.QrCodes;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.UUID;

@RestController
public class QrImageController {

    private final QrCodes codes;

    public QrImageController(QrCodes codes) {
        this.codes = codes;
    }

    /** The picture of a QR code customers can pay to. Public: it is shown at checkout. */
    @GetMapping("/api/v1/payments/qr-codes/{id}/image")
    @SecurityRequirements
    public ResponseEntity<byte[]> image(@PathVariable UUID id) {
        QrCodes.Image image = codes.image(id).orElseThrow(() -> new BusinessException(PaymentErrorCode.QR_CODE_NOT_FOUND));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
                .header("X-Content-Type-Options", "nosniff").body(image.bytes());
    }
}
