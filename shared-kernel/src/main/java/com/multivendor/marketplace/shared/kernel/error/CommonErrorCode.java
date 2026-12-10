package com.multivendor.marketplace.shared.kernel.error;

import com.multivendor.marketplace.shared.kernel.api.ApiMessages;
import org.springframework.http.HttpStatus;

public enum CommonErrorCode implements ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, ApiMessages.VALIDATION_FAILED),
    MALFORMED_REQUEST(HttpStatus.BAD_REQUEST, "The request could not be read. Please check the data and try again."),
    BAD_REQUEST(HttpStatus.BAD_REQUEST, "The request could not be processed. Please check the data and try again."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "Please sign in to continue."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "You do not have permission to perform this action."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "The requested resource was not found."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "This action is not supported for this resource."),
    NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "The requested response format is not supported."),
    CONFLICT(HttpStatus.CONFLICT, "This action conflicts with the current state. Please refresh and try again."),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT, "This record was changed by someone else. Please refresh and try again."),
    PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "The request is too large."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "The request content type is not supported. Send JSON."),
    BUSINESS_RULE_VIOLATION(HttpStatus.UNPROCESSABLE_CONTENT, "The request breaks a business rule."),
    TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "Too many attempts. Please wait a moment and try again."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to proceed. Please try again or contact IT support."),
    UPSTREAM_ERROR(HttpStatus.BAD_GATEWAY, "Unable to proceed. Please try again or contact IT support."),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "The service is temporarily unavailable. Please try again in a few minutes."),
    GATEWAY_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "The server took too long to respond. Please try again in a few minutes.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    CommonErrorCode(HttpStatus httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    @Override
    public String code() {
        return name();
    }

    @Override
    public HttpStatus httpStatus() {
        return httpStatus;
    }

    @Override
    public String defaultMessage() {
        return defaultMessage;
    }

    /** The generic code for an HTTP status, used when nothing more specific is known. */
    public static CommonErrorCode forStatus(int status) {
        return switch (status) {
            case 400 -> BAD_REQUEST;
            case 401 -> UNAUTHORIZED;
            case 403 -> FORBIDDEN;
            case 404 -> NOT_FOUND;
            case 405 -> METHOD_NOT_ALLOWED;
            case 406 -> NOT_ACCEPTABLE;
            case 409 -> CONFLICT;
            case 413 -> PAYLOAD_TOO_LARGE;
            case 415 -> UNSUPPORTED_MEDIA_TYPE;
            case 422 -> BUSINESS_RULE_VIOLATION;
            case 429 -> TOO_MANY_REQUESTS;
            case 502 -> UPSTREAM_ERROR;
            case 503 -> SERVICE_UNAVAILABLE;
            case 504 -> GATEWAY_TIMEOUT;
            default -> status >= 400 && status < 500 ? BAD_REQUEST : INTERNAL_ERROR;
        };
    }
}
