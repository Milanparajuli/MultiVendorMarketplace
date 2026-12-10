package com.multivendor.marketplace.inventory;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum InventoryErrorCode implements ErrorCode {

    STOCK_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "Stock item not found."),
    INSUFFICIENT_STOCK(HttpStatus.CONFLICT, "Some items are no longer available in the requested quantity."),
    BELOW_RESERVED(HttpStatus.UNPROCESSABLE_CONTENT, "Physical stock cannot go below the units reserved for open orders."),
    REASON_REQUIRED(HttpStatus.UNPROCESSABLE_CONTENT, "Please give a reason for this stock change."),
    RESERVATION_NOT_FOUND(HttpStatus.NOT_FOUND, "Reservation not found."),
    RESERVATION_REFERENCE_CONFLICT(HttpStatus.CONFLICT, "A different reservation already uses this reference."),
    RESERVATION_LINE_NOT_RESERVED(HttpStatus.CONFLICT, "These items are no longer reserved for this order."),
    RESERVATION_EXPIRED(HttpStatus.CONFLICT, "The items are no longer held for this order."),
    RETURN_ALREADY_RECORDED(HttpStatus.CONFLICT, "This return has already been recorded."),
    WAREHOUSE_NOT_FOUND(HttpStatus.NOT_FOUND, "Warehouse not found."),
    WAREHOUSE_CODE_TAKEN(HttpStatus.CONFLICT, "Another of your warehouses already uses this code."),
    WAREHOUSE_LIMIT_REACHED(HttpStatus.UNPROCESSABLE_CONTENT, "A store can have up to 20 warehouses."),
    WAREHOUSE_INACTIVE(HttpStatus.UNPROCESSABLE_CONTENT, "This warehouse is closed. Open it again or choose another."),
    WAREHOUSE_NOT_EMPTY(HttpStatus.CONFLICT, "This warehouse still holds stock. Move or count it out first."),
    DEFAULT_WAREHOUSE_REQUIRED(HttpStatus.UNPROCESSABLE_CONTENT, "Your main warehouse cannot be closed. Make another one the main warehouse first."),
    WAREHOUSE_STOCK_SHORT(HttpStatus.CONFLICT, "This warehouse does not hold that many units."),
    SAME_WAREHOUSE(HttpStatus.UNPROCESSABLE_CONTENT, "Choose two different warehouses."),
    TRANSFER_STOCK_SHORT(HttpStatus.CONFLICT, "Some items cannot be sent in the requested quantity from this warehouse."),
    TRANSFER_REFERENCE_CONFLICT(HttpStatus.CONFLICT, "This transfer was already recorded with different items."),
    TRANSFER_NOT_DISPATCHED(HttpStatus.CONFLICT, "This transfer has not been dispatched."),
    TRANSFER_RECEIPT_EXCEEDS_SENT(HttpStatus.UNPROCESSABLE_CONTENT, "More units are being received than were sent.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    InventoryErrorCode(HttpStatus httpStatus, String defaultMessage) {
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
