package com.multivendor.marketplace.payment;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Every business error this service can return. Rules (checked by ErrorCodeConventionTest): UPPER_SNAKE_CASE
 * names, a 4xx status (never 5xx), and a plain sentence ending in a period that tells the user what is wrong.
 * Example: ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found."),
 */
public enum PaymentErrorCode implements ErrorCode {

    PAYMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "Payment not found."),
    ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found."),
    ORDER_NOT_PAYABLE(HttpStatus.UNPROCESSABLE_CONTENT, "This order can no longer be paid."),
    ONLINE_PAYMENT_NOT_OFFERED(HttpStatus.UNPROCESSABLE_CONTENT, "This order is not paid online. Online payment is only for orders placed with eSewa or Khalti."),
    NOTHING_TO_PAY(HttpStatus.CONFLICT, "Nothing is left to pay on this order."),
    PAYMENT_METHOD_UNAVAILABLE(HttpStatus.UNPROCESSABLE_CONTENT, "This payment method is not available right now. Please choose another one."),
    PAYMENT_IN_PROGRESS(HttpStatus.CONFLICT, "A payment for this order is still in progress. Please finish it, or try again in a few minutes."),
    PAYMENT_ALREADY_RECEIVED(HttpStatus.CONFLICT, "We have received a payment for this order. Please refresh to see what is left to pay."),
    AMOUNT_BELOW_PROVIDER_MINIMUM(HttpStatus.UNPROCESSABLE_CONTENT, "Khalti accepts payments of Rs 10 or more. Please choose another payment method."),
    PAYMENT_CALLBACK_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "We could not accept this payment response. If you paid, the payment will be confirmed shortly."),
    IDEMPOTENCY_KEY_REUSED(HttpStatus.UNPROCESSABLE_CONTENT, "This Idempotency-Key was already used for a different request. Use a new key for a new request."),
    REQUEST_IN_PROGRESS(HttpStatus.CONFLICT, "The same request is still being processed. Please wait a moment and try again."),
    TEST_CREDENTIALS_NOT_ALLOWED(HttpStatus.UNPROCESSABLE_CONTENT, "Sandbox credentials cannot be used here. Enter the live merchant credentials."),
    PROVIDER_NOT_CONFIGURED(HttpStatus.NOT_FOUND, "This payment method is not set up."),
    REFUND_NOT_FOUND(HttpStatus.NOT_FOUND, "Refund not found."),
    PAYMENT_NOT_RECEIVED(HttpStatus.UNPROCESSABLE_CONTENT, "Only received payments can be refunded."),
    REFUND_EXCEEDS_PAID(HttpStatus.UNPROCESSABLE_CONTENT, "The refund is more than what was received and not yet refunded."),
    REFUND_ALREADY_DECIDED(HttpStatus.CONFLICT, "This refund has already been approved or rejected."),
    REFUND_SAME_PERSON(HttpStatus.FORBIDDEN, "Another person must approve a refund you requested."),
    REFUND_SOURCE_REQUIRED(HttpStatus.UNPROCESSABLE_CONTENT, "Choose where this refund was sent from: it cannot go back through cash on delivery."),
    REFUND_REFERENCE_TAKEN(HttpStatus.CONFLICT, "This refund reference is already recorded for this payment."),
    QR_CODE_NOT_FOUND(HttpStatus.NOT_FOUND, "QR code not found."),
    QR_CODE_NAME_TAKEN(HttpStatus.CONFLICT, "Another QR code already has this name. Please choose a different name."),
    QR_CODE_LIMIT_REACHED(HttpStatus.UNPROCESSABLE_CONTENT, "You can have at most 10 QR codes. Remove one you no longer use first."),
    QR_IMAGE_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "Upload the QR as a PNG, JPEG or WebP image of at most 1 MB."),
    METHOD_NOT_SET_UP(HttpStatus.UNPROCESSABLE_CONTENT, "This payment method is not set up for this marketplace yet. Please choose another one."),
    WRONG_PAYMENT_METHOD(HttpStatus.UNPROCESSABLE_CONTENT, "This order was placed with another payment method."),
    PAYMENT_REFERENCE_TAKEN(HttpStatus.CONFLICT, "A payment with this reference has already been reported. Please check the reference."),
    TOO_MANY_PAYMENT_REPORTS(HttpStatus.UNPROCESSABLE_CONTENT, "This order already has 3 payments waiting to be checked. Please wait for them to be checked."),
    PAYMENT_ALREADY_DECIDED(HttpStatus.CONFLICT, "This payment has already been verified or rejected."),
    VERIFY_SAME_PERSON(HttpStatus.FORBIDDEN, "Another person must verify a payment you recorded or made.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    PaymentErrorCode(HttpStatus httpStatus, String defaultMessage) {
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
