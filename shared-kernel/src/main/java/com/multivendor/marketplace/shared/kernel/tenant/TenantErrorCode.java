package com.multivendor.marketplace.shared.kernel.tenant;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** Errors of the tenant (marketplace) checks every service applies. */
public enum TenantErrorCode implements ErrorCode {

    TENANT_NOT_FOUND(HttpStatus.NOT_FOUND, "This marketplace was not found."),
    TENANT_MISMATCH(HttpStatus.FORBIDDEN, "You are signed in to a different marketplace. Please sign in again."),
    TENANT_SUSPENDED(HttpStatus.FORBIDDEN, "This marketplace is currently unavailable."),
    TENANT_READ_ONLY(HttpStatus.FORBIDDEN, "This marketplace is read-only until its subscription is renewed."),
    TENANT_NOT_READY(HttpStatus.CONFLICT, "This marketplace is still being set up. Please try again shortly."),
    MARKETPLACE_UPGRADING(HttpStatus.SERVICE_UNAVAILABLE, "This marketplace is being updated. Please try again in a few minutes."),
    /** This service instance has no database connection free for the marketplace right now: retry in a moment. */
    MARKETPLACE_BUSY(HttpStatus.SERVICE_UNAVAILABLE, "This marketplace is very busy right now. Please try again in a moment."),
    FEATURE_NOT_IN_PLAN(HttpStatus.FORBIDDEN, "This feature is not included in this marketplace's plan."),
    QUOTA_EXCEEDED(HttpStatus.UNPROCESSABLE_CONTENT, "The plan's limit for this has been reached.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    TenantErrorCode(HttpStatus httpStatus, String defaultMessage) {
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
