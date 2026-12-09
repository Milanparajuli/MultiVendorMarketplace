package com.multivendor.marketplace.shared.kernel.api;

/**
 * One problem with one input value.
 *
 * @param field   the request field, query parameter or path variable at fault; {@code null} for whole-request rules
 * @param code    machine-readable reason, e.g. {@code NotBlank}, {@code Size}, {@code INVALID_FORMAT}
 * @param message human-readable explanation
 */
public record ApiFieldError(String field, String code, String message) {
}
