package com.multivendor.marketplace.finance;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Every business error this service can return. Rules (checked by ErrorCodeConventionTest): UPPER_SNAKE_CASE
 * names, a 4xx status (never 5xx), and a plain sentence ending in a period that tells the user what is wrong.
 * Example: ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found."),
 */
public enum FinanceErrorCode implements ErrorCode {
    PAYOUT_SCHEDULE_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "Choose at least one payout day: weekdays for weekly, dates for monthly."),
    SETTLEMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "Settlement not found."),
    SETTLEMENT_IN_PROGRESS(HttpStatus.CONFLICT, "Another settlement is being prepared; approve or cancel it first."),
    NOTHING_TO_SETTLE(HttpStatus.UNPROCESSABLE_CONTENT, "No store has anything eligible to settle yet."),
    SETTLEMENT_NOT_DRAFT(HttpStatus.CONFLICT, "This settlement has already been approved or cancelled."),
    SAME_PERSON(HttpStatus.FORBIDDEN, "A second person must approve what you prepared."),
    STATEMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "Statement not found."),
    STATEMENT_NOT_PAYABLE(HttpStatus.UNPROCESSABLE_CONTENT, "This statement cannot be paid now: it is held, paid, has nothing to pay or is not approved."),
    STATEMENT_NOT_HELD(HttpStatus.UNPROCESSABLE_CONTENT, "This statement is not held."),
    PAYOUT_EXCEEDS_BALANCE(HttpStatus.UNPROCESSABLE_CONTENT, "This is more than is left to pay on the statement."),
    PAYOUT_REFERENCE_TAKEN(HttpStatus.CONFLICT, "Another payout already has this reference."),
    PAYOUT_DATE_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "The payout date cannot be in the future or before the settlement."),
    PAYOUT_NOT_FOUND(HttpStatus.NOT_FOUND, "Payout not found."),
    PAYOUT_ALREADY_FAILED(HttpStatus.CONFLICT, "This payout is already marked as failed."),
    TDS_RATE_DATE_TAKEN(HttpStatus.CONFLICT, "A TDS rate already starts on this date."),
    TDS_RATE_IN_USE(HttpStatus.UNPROCESSABLE_CONTENT, "A TDS rate can only be set from today onwards.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    FinanceErrorCode(HttpStatus httpStatus, String defaultMessage) {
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
