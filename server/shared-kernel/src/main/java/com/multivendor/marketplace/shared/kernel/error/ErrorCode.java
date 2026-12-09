package com.multivendor.marketplace.shared.kernel.error;

import org.springframework.http.HttpStatus;

/**
 * A stable, machine-readable error. Each service declares its own domain codes in an enum
 * implementing this interface; {@link CommonErrorCode} holds the ones every service shares.
 */
public interface ErrorCode {

    /** The code sent to clients, e.g. {@code VENDOR_NOT_FOUND}. Never rename one that clients may rely on. */
    String code();

    HttpStatus httpStatus();

    /** A message safe to show to end users. */
    String defaultMessage();
}
