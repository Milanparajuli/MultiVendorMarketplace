package com.multivendor.marketplace.device;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum DeviceErrorCode implements ErrorCode {

    DEVICE_NOT_FOUND(HttpStatus.NOT_FOUND, "Device not found.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    DeviceErrorCode(HttpStatus httpStatus, String defaultMessage) {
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
