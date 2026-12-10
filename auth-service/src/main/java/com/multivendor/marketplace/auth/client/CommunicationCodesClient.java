package com.multivendor.marketplace.auth.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import java.time.Instant;
import java.util.UUID;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/** One-time codes, emailed and checked by communication-service. Scope {@code communication.codes}. */
@HttpExchange("/internal/v1/codes")
public interface CommunicationCodesClient {

    @PostExchange
    ApiResponse<Issued> send(@RequestBody SendRequest body);

    @PostExchange("/verify")
    ApiResponse<Void> verify(@RequestBody VerifyRequest body);

    /** @param purpose EMAIL_VERIFICATION or PASSWORD_RESET */
    record SendRequest(String purpose, UUID userId, String email, String fullName) {
    }

    record VerifyRequest(String purpose, UUID userId, String code) {

        @Override
        public String toString() {
            return "VerifyRequest[purpose=" + purpose + ", userId=" + userId + ", code=***]";
        }
    }

    record Issued(Instant expiresAt, Instant resendAfter) {
    }
}
