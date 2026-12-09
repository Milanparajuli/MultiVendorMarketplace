package com.multivendor.marketplace.scheduler;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Every business error this service can return. Rules (checked by ErrorCodeConventionTest): UPPER_SNAKE_CASE
 * names, a 4xx status (never 5xx), and a plain sentence ending in a period that tells the user what is wrong.
 * Example: ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found."),
 */
public enum SchedulerErrorCode implements ErrorCode {
    JOB_NOT_FOUND(HttpStatus.NOT_FOUND, "This job does not exist."),
    MARKETPLACE_NOT_SCHEDULED(HttpStatus.NOT_FOUND, "No jobs run for this marketplace. It may still be being set up, or it was closed."),
    SCHEDULE_TOO_FREQUENT(HttpStatus.UNPROCESSABLE_CONTENT, "This job cannot run that often."),
    JOB_PAUSED(HttpStatus.CONFLICT, "This job is paused for this marketplace or everywhere. Resume it first.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    SchedulerErrorCode(HttpStatus httpStatus, String defaultMessage) {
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
