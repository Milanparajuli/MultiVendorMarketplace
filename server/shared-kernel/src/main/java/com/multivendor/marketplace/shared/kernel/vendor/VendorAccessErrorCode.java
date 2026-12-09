package com.multivendor.marketplace.shared.kernel.vendor;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** Errors of the vendor access checks shared by every service that acts on a vendor's data. */
public enum VendorAccessErrorCode implements ErrorCode {

    VENDOR_NOT_FOUND(HttpStatus.NOT_FOUND, "Vendor not found."),
    VENDOR_PERMISSION_DENIED(HttpStatus.FORBIDDEN, "You do not have permission to do this for this vendor."),
    VENDOR_NOT_ACTIVE(HttpStatus.CONFLICT, "The vendor is not active."),
    CONFLICT_OF_INTEREST(HttpStatus.FORBIDDEN, "You cannot review or moderate a vendor you belong to.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    VendorAccessErrorCode(HttpStatus httpStatus, String defaultMessage) {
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
