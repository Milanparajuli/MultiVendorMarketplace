package com.multivendor.marketplace.tenant;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Every business error this service can return. Rules (checked by ErrorCodeConventionTest): UPPER_SNAKE_CASE
 * names, a 4xx status (never 5xx), and a plain sentence ending in a period that tells the user what is wrong.
 * Example: ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found."),
 */
public enum TenancyErrorCode implements ErrorCode {

    PLAN_NOT_FOUND(HttpStatus.NOT_FOUND, "Plan not found."),
    PLAN_CODE_TAKEN(HttpStatus.CONFLICT, "A plan with this code already exists."),
    PLAN_NOT_ACTIVE(HttpStatus.UNPROCESSABLE_CONTENT, "This plan is no longer offered."),
    UNKNOWN_FEATURE(HttpStatus.UNPROCESSABLE_CONTENT, "This feature does not exist."),
    UNKNOWN_QUOTA(HttpStatus.UNPROCESSABLE_CONTENT, "This limit does not exist."),
    SLUG_TAKEN(HttpStatus.CONFLICT, "This marketplace address is already taken."),
    SLUG_RESERVED(HttpStatus.UNPROCESSABLE_CONTENT, "This marketplace address is reserved. Please choose another."),
    INVALID_TENANT_TRANSITION(HttpStatus.CONFLICT, "The marketplace cannot be changed this way in its current status."),
    DOMAIN_TAKEN(HttpStatus.CONFLICT, "This domain is already used by a marketplace."),
    UNKNOWN_SERVICE(HttpStatus.UNPROCESSABLE_CONTENT, "This service does not hold marketplace data."),
    DATABASE_USERNAME_INVALID(HttpStatus.UNPROCESSABLE_CONTENT,
            "Use 1 to 63 lower-case letters, digits or '_' for the database username, starting with a letter and not with 'mvm_' or 'pg_'."),
    DATABASE_USERNAME_TAKEN(HttpStatus.CONFLICT, "This database username already exists on that server. Please choose another."),
    DATABASE_NAME_TAKEN(HttpStatus.CONFLICT, "A database with this marketplace's name already exists on that server."),
    DATABASE_SERVER_INVALID(HttpStatus.UNPROCESSABLE_CONTENT,
            "Enter the database server's JDBC URL with its host and port, and its admin username and password."),
    DATABASE_SERVER_UNREACHABLE(HttpStatus.UNPROCESSABLE_CONTENT,
            "The database server could not be reached with that admin login. Check the URL, username and password."),
    DATABASE_SERVER_NOT_ALLOWED(HttpStatus.UNPROCESSABLE_CONTENT,
            "That admin login may not create databases and logins (it needs CREATEDB and CREATEROLE).");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    TenancyErrorCode(HttpStatus httpStatus, String defaultMessage) {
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
