package com.multivendor.marketplace.order;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum OrderErrorCode implements ErrorCode {

    ADDRESS_NOT_FOUND(HttpStatus.NOT_FOUND, "Address not found."),
    ADDRESS_LIMIT_REACHED(HttpStatus.UNPROCESSABLE_CONTENT, "You can save up to 10 addresses. Please remove one first."),
    CART_EMPTY(HttpStatus.UNPROCESSABLE_CONTENT, "Your cart is empty."),
    CART_LIMIT_REACHED(HttpStatus.UNPROCESSABLE_CONTENT, "Your cart can hold up to 50 different items."),
    CART_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "This item is not in your cart."),
    PRODUCT_UNAVAILABLE(HttpStatus.UNPROCESSABLE_CONTENT, "Some items are no longer available. Please remove them from your cart."),
    INSUFFICIENT_STOCK(HttpStatus.CONFLICT, "Some items do not have enough stock. Please reduce the quantity."),
    PAYMENT_METHOD_UNAVAILABLE(HttpStatus.UNPROCESSABLE_CONTENT, "This payment method is not available right now. Please choose another."),
    TOO_MANY_VENDORS(HttpStatus.UNPROCESSABLE_CONTENT, "One order can include items from up to 20 stores."),
    PRICE_CHANGED(HttpStatus.CONFLICT, "Prices or your total have changed. Please review your order before placing it."),
    COUPON_NOT_FOUND(HttpStatus.NOT_FOUND, "This coupon code does not exist."),
    COUPON_NOT_ACTIVE(HttpStatus.UNPROCESSABLE_CONTENT, "This coupon is not valid at the moment."),
    COUPON_MINIMUM_NOT_MET(HttpStatus.UNPROCESSABLE_CONTENT, "Your order does not reach this coupon's minimum value."),
    COUPON_ALREADY_USED(HttpStatus.UNPROCESSABLE_CONTENT, "You have already used this coupon."),
    COUPON_USAGE_LIMIT_REACHED(HttpStatus.UNPROCESSABLE_CONTENT, "This coupon has been fully used."),
    COUPON_CODE_TAKEN(HttpStatus.CONFLICT, "A coupon with this code already exists."),
    COUPON_FIRST_ORDER_ONLY(HttpStatus.UNPROCESSABLE_CONTENT, "This coupon is only for your first order."),
    ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found."),
    RETURN_NOT_FOUND(HttpStatus.NOT_FOUND, "Return request not found."),
    RETURN_NOT_ALLOWED(HttpStatus.UNPROCESSABLE_CONTENT, "This item can be returned only after delivery, while its return window is open."),
    RETURN_QUANTITY_EXCEEDED(HttpStatus.UNPROCESSABLE_CONTENT, "That is more units than were delivered and not already being returned."),
    INVALID_RETURN_TRANSITION(HttpStatus.CONFLICT, "This return request is no longer in a state that allows that."),
    ORDER_NOT_PAYABLE(HttpStatus.CONFLICT, "This order has nothing left to pay."),
    PAYMENT_DEADLINE_PASSED(HttpStatus.CONFLICT, "The time to pay for this order has passed."),
    ORDER_NOT_CANCELLABLE(HttpStatus.UNPROCESSABLE_CONTENT, "This order can no longer be cancelled; items already dispatched can be refused or returned."),
    INVALID_ORDER_TRANSITION(HttpStatus.UNPROCESSABLE_CONTENT, "This action is not allowed in the order's current status."),
    LABEL_NOT_AVAILABLE(HttpStatus.CONFLICT, "A shipping label can be printed once the order is accepted."),
    ADDRESS_LOCATION_REQUIRED(HttpStatus.UNPROCESSABLE_CONTENT, "Delivery here is priced by distance: put your address on the map first."),
    DELIVERY_OUT_OF_AREA(HttpStatus.UNPROCESSABLE_CONTENT, "A store in your cart does not deliver this far. Remove its items or choose a nearer address."),
    DELIVERY_SETTINGS_INVALID(HttpStatus.BAD_REQUEST, "These delivery settings are not valid."),
    INVALID_DATE_RANGE(HttpStatus.BAD_REQUEST, "Choose a range that ends after it starts and spans at most 400 days."),
    PAYMENT_REQUIRED_BEFORE_ACCEPTANCE(HttpStatus.UNPROCESSABLE_CONTENT, "This order is not paid yet. You can accept it once the payment is confirmed."),
    PAYMENT_REQUIRED_BEFORE_DISPATCH(HttpStatus.UNPROCESSABLE_CONTENT, "Prepaid orders can be dispatched only when fully paid.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    OrderErrorCode(HttpStatus httpStatus, String defaultMessage) {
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
