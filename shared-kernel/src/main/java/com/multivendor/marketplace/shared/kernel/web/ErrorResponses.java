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
        return ResponseEntity.status(code.httpStatus())
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.error(code.code(), ApiMessages.forError(code, message), errors));
    }
}
