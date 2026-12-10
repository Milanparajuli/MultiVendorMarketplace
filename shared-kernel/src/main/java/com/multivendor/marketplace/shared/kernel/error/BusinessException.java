package com.multivendor.marketplace.shared.kernel.error;

import com.multivendor.marketplace.shared.kernel.api.ApiFieldError;

import java.util.List;

/**
 * The exception services throw for any expected failure. It is turned into the standard
 * {@link com.multivendor.marketplace.shared.kernel.api.ApiResponse} with the code's HTTP status.
 * The message must be safe to show to end users: never put internal details in it.
 */
public class BusinessException extends RuntimeException {

    private final transient ErrorCode errorCode;
    private final transient List<ApiFieldError> fieldErrors;

    public BusinessException(ErrorCode errorCode) {
        this(errorCode, errorCode.defaultMessage(), List.of());
    }

    public BusinessException(ErrorCode errorCode, String message) {
        this(errorCode, message, List.of());
    }

    public BusinessException(ErrorCode errorCode, String message, List<ApiFieldError> fieldErrors) {
        super(message);
        this.errorCode = errorCode;
        this.fieldErrors = List.copyOf(fieldErrors);
    }

    /** Rejects one input value, reported like a validation error. */
    public static BusinessException invalidField(String field, String code, String message) {
        return new BusinessException(CommonErrorCode.VALIDATION_FAILED, CommonErrorCode.VALIDATION_FAILED.defaultMessage(),
                List.of(new ApiFieldError(field, code, message)));
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public List<ApiFieldError> getFieldErrors() {
        return fieldErrors;
    }
}
