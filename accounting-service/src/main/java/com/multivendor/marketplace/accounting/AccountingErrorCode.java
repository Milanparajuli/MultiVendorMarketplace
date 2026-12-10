package com.multivendor.marketplace.accounting;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Every business error this service can return. Rules (checked by ErrorCodeConventionTest): UPPER_SNAKE_CASE
 * names, a 4xx status (never 5xx), and a plain sentence ending in a period that tells the user what is wrong.
 * Example: ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found."),
 */
public enum AccountingErrorCode implements ErrorCode {
    DATE_OUTSIDE_CALENDAR(HttpStatus.UNPROCESSABLE_CONTENT, "This date is outside the Bikram Sambat calendar the books know (2070 to 2088 BS)."),
    INVALID_DATE_RANGE(HttpStatus.UNPROCESSABLE_CONTENT, "The start date must be on or before the end date, at most one fiscal year apart."),
    ACCOUNT_NOT_FOUND(HttpStatus.NOT_FOUND, "Account not found."),
    ACCOUNT_CODE_TAKEN(HttpStatus.CONFLICT, "Another account already uses this code."),
    SYSTEM_ACCOUNT_LOCKED(HttpStatus.UNPROCESSABLE_CONTENT, "This control account is kept by the system and cannot be changed or posted to by hand."),
    ACCOUNT_INACTIVE(HttpStatus.UNPROCESSABLE_CONTENT, "This account is closed; reopen it or choose another."),
    ACCOUNT_HAS_BALANCE(HttpStatus.UNPROCESSABLE_CONTENT, "An account with a balance cannot be closed."),
    ENTRY_NOT_BALANCED(HttpStatus.UNPROCESSABLE_CONTENT, "Debits and credits must be equal, with at least two lines."),
    ENTRY_NOT_FOUND(HttpStatus.NOT_FOUND, "Journal entry not found."),
    ENTRY_ALREADY_REVERSED(HttpStatus.CONFLICT, "This entry has already been reversed."),
    ENTRY_NOT_REVERSIBLE(HttpStatus.UNPROCESSABLE_CONTENT, "Reversals and year-end closing entries cannot be reversed."),
    DRAFT_NOT_FOUND(HttpStatus.NOT_FOUND, "Journal voucher not found."),
    DRAFT_ALREADY_DECIDED(HttpStatus.CONFLICT, "This voucher has already been approved or rejected."),
    SAME_PERSON(HttpStatus.FORBIDDEN, "A second person must approve what you prepared."),
    PERIOD_NOT_FOUND(HttpStatus.NOT_FOUND, "Period not found."),
    PERIOD_CLOSED(HttpStatus.UNPROCESSABLE_CONTENT, "This period is closed; nothing can be posted into it."),
    EARLIER_PERIOD_OPEN(HttpStatus.UNPROCESSABLE_CONTENT, "Close the earlier periods first."),
    LATER_PERIOD_CLOSED(HttpStatus.UNPROCESSABLE_CONTENT, "Reopen the later periods first."),
    PERIOD_NOT_OVER(HttpStatus.UNPROCESSABLE_CONTENT, "A period can be closed only after it has ended."),
    VOUCHERS_PENDING(HttpStatus.UNPROCESSABLE_CONTENT, "Approve or reject the vouchers waiting in this period first."),
    FISCAL_YEAR_NOT_FOUND(HttpStatus.NOT_FOUND, "Fiscal year not found."),
    FISCAL_YEAR_CLOSED(HttpStatus.UNPROCESSABLE_CONTENT, "This fiscal year is closed."),
    PAN_REQUIRED(HttpStatus.UNPROCESSABLE_CONTENT, "A VAT-registered business needs its 9-digit PAN.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    AccountingErrorCode(HttpStatus httpStatus, String defaultMessage) {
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
