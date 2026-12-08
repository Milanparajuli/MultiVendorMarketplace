package com.multivendor.marketplace.common.web;

import com.multivendor.marketplace.common.api.ApiFieldError;
import com.multivendor.marketplace.common.api.ApiMessages;
import com.multivendor.marketplace.common.api.ApiResponse;
import com.multivendor.marketplace.common.error.ErrorCode;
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
