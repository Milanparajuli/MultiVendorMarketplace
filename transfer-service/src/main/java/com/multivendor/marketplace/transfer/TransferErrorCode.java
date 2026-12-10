package com.multivendor.marketplace.transfer;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Every business error this service can return. Rules (checked by ErrorCodeConventionTest): UPPER_SNAKE_CASE
 * names, a 4xx status (never 5xx), and a plain sentence ending in a period that tells the user what is wrong.
 * Example: ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found."),
 */
public enum TransferErrorCode implements ErrorCode {
    TRANSFER_NOT_FOUND(HttpStatus.NOT_FOUND, "Transfer not found."),
    SAME_WAREHOUSE(HttpStatus.UNPROCESSABLE_CONTENT, "Choose two different warehouses."),
    INVALID_STATUS_TRANSITION(HttpStatus.UNPROCESSABLE_CONTENT, "This action is not allowed in the current status."),
    RECEIPT_LINES_MISMATCH(HttpStatus.UNPROCESSABLE_CONTENT, "List every item of the transfer once, with what arrived."),
    RECEIPT_IN_PROGRESS(HttpStatus.CONFLICT, "A receipt with other numbers is being recorded for this transfer. Retry it with the same numbers.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    TransferErrorCode(HttpStatus httpStatus, String defaultMessage) {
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
}
