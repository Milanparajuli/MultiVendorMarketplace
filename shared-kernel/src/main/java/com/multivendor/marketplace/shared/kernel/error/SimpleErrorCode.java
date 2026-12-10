package com.multivendor.marketplace.shared.kernel.error;

import org.springframework.http.HttpStatus;

/** An error code known only at runtime, e.g. one relayed from another service. */
public record SimpleErrorCode(String code, HttpStatus httpStatus, String defaultMessage) implements ErrorCode {
}
