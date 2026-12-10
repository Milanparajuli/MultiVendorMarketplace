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
    PAN_REQUIRED(HttpStatus.UNPROCESSABLE_CONTENT, "A VAT-registered business needs its 9-digit PAN."),
    INVOICE_NOT_FOUND(HttpStatus.NOT_FOUND, "Invoice not found."),
    CREDIT_EXCEEDS_INVOICE(HttpStatus.UNPROCESSABLE_CONTENT, "A credit note cannot exceed what is left on the invoice."),
    NOT_CREDITABLE(HttpStatus.UNPROCESSABLE_CONTENT, "Only an active tax invoice can be credited."),
    SUPPLIER_NOT_FOUND(HttpStatus.NOT_FOUND, "Supplier not found."),
    SUPPLIER_PAN_TAKEN(HttpStatus.CONFLICT, "Another supplier already has this PAN."),
    BILL_NOT_FOUND(HttpStatus.NOT_FOUND, "Bill not found."),
    BILL_NUMBER_TAKEN(HttpStatus.CONFLICT, "This supplier's bill with this number is already recorded."),
    BILL_ALREADY_PAID(HttpStatus.CONFLICT, "This bill has already been paid."),
    INPUT_VAT_NOT_ALLOWED(HttpStatus.UNPROCESSABLE_CONTENT, "VAT can be claimed only on a VAT-registered supplier's bill."),
    EXPENSE_ACCOUNT_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "Choose an active expense or asset account that is not a control account."),
    PAYMENT_ACCOUNT_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "Choose an active cash, bank or wallet account."),
    TDS_RULE_NOT_FOUND(HttpStatus.NOT_FOUND, "TDS rule not found."),
    CHALLAN_TAKEN(HttpStatus.CONFLICT, "This challan number is already recorded."),
    NOTHING_TO_DEPOSIT(HttpStatus.UNPROCESSABLE_CONTENT, "Nothing is owed to IRD for this period."),
    DEPOSIT_EXCEEDS_DUE(HttpStatus.UNPROCESSABLE_CONTENT, "The deposit is more than is owed for this period."),
    VOUCHER_TYPE_MISMATCH(HttpStatus.UNPROCESSABLE_CONTENT,
            "These lines make a different voucher: payment when cash or bank is credited, receipt when debited, contra when only cash and bank accounts are used, otherwise journal."),
    COUNTERPARTY_REQUIRED(HttpStatus.UNPROCESSABLE_CONTENT, "Say whom the money was paid to or received from."),
    CASH_LIMIT_EXCEEDED(HttpStatus.UNPROCESSABLE_CONTENT, "This much cash at once is not allowed: use a bank (cheque or transfer).");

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
