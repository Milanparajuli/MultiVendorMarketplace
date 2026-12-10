package com.multivendor.marketplace.shared.kernel.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.multivendor.marketplace.shared.kernel.web.TraceContext;

import java.time.Instant;
import java.util.List;

/**
 * The one response envelope used by every endpoint of every service, for success, business errors,
 * validation errors and infrastructure errors alike. Only the values change, never the shape:
 * every field is always present, {@code data} and {@code errors} are {@code null} when empty.
 *
 * @param status    {@code true} for success, {@code false} for any error
 * @param code      machine-readable outcome, {@code SUCCESS} or an error code such as {@code VALIDATION_FAILED}
 * @param message   human-readable summary that is safe to show to the user
 * @param data      the payload on success; {@code null} on error
 * @param errors    field-level problems on validation errors; {@code null} otherwise
 * @param timestamp when the response was produced (UTC)
 * @param traceId   correlation id, also returned in the {@code X-Request-Id} header; quote it to support
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"status", "code", "message", "data", "errors", "timestamp", "traceId"})
public record ApiResponse<T>(
        boolean status,
        String code,
        String message,
        T data,
        List<ApiFieldError> errors,
        Instant timestamp,
        String traceId) {

    public static final String SUCCESS_CODE = "SUCCESS";

    public static <T> ApiResponse<T> ok(T data, String message) {
        return new ApiResponse<>(true, SUCCESS_CODE, message, data, null, Instant.now(), TraceContext.currentTraceId());
    }

    public static ApiResponse<Void> ok(String message) {
        return ok(null, message);
    }

    public static ApiResponse<Void> error(String code, String message, List<ApiFieldError> errors) {
        List<ApiFieldError> safeErrors = errors == null || errors.isEmpty() ? null : List.copyOf(errors);
        return new ApiResponse<>(false, code, message, null, safeErrors, Instant.now(), TraceContext.currentTraceId());
    }
}
