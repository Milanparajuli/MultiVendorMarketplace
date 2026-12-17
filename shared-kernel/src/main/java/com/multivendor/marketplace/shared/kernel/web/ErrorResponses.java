package com.multivendor.marketplace.shared.kernel.web;

import com.multivendor.marketplace.shared.kernel.api.ApiFieldError;
import com.multivendor.marketplace.shared.kernel.api.ApiMessages;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;

import java.util.List;

/** Builds error responses in the standard envelope; wording rules applied by {@link ApiMessages#forError}. */
public final class ErrorResponses {

    private ErrorResponses() {
    }

    public static ResponseEntity<ApiResponse<Void>> of(ErrorCode code) {
        return of(code, code.defaultMessage(), null);
    }

    public static ResponseEntity<ApiResponse<Void>> of(ErrorCode code, String message) {
        return of(code, message, null);
    }

    public static ResponseEntity<ApiResponse<Void>> of(ErrorCode code, String message, List<ApiFieldError> errors) {
        ResponseEntity.BodyBuilder response = ResponseEntity.status(code.httpStatus()).cacheControl(CacheControl.noStore());
        String retryAfter = retryAfterSeconds(code);
        if (retryAfter != null) {
            response.header("Retry-After", retryAfter);
        }
        return response.body(ApiResponse.error(code.code(), ApiMessages.forError(code, message), errors));
    }

    /** How long a client should wait before retrying, for errors that are momentary; null for the others. */
    static String retryAfterSeconds(ErrorCode code) {
        return code == com.multivendor.marketplace.shared.kernel.tenant.TenantErrorCode.MARKETPLACE_BUSY ? "2" : null;
    }
}
