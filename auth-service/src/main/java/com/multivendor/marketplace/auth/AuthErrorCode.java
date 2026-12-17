package com.multivendor.marketplace.auth;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum AuthErrorCode implements ErrorCode {

    EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "An account with this email already exists."),
    PHONE_ALREADY_REGISTERED(HttpStatus.CONFLICT, "An account with this phone number already exists."),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Email or password is incorrect."),
    ACCOUNT_TEMPORARILY_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "Too many failed sign-in attempts; try again later."),
    ACCOUNT_DISABLED(HttpStatus.FORBIDDEN, "This account is disabled; contact support."),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "Your session has expired; sign in again."),
    INVALID_CLIENT_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Invalid client credentials."),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "User not found."),
    CURRENT_PASSWORD_INCORRECT(HttpStatus.UNPROCESSABLE_CONTENT, "The current password is incorrect."),
    ACCOUNT_DELETED(HttpStatus.CONFLICT, "This account has been closed and cannot be changed."),
    ACCOUNT_HAS_ROLES(HttpStatus.CONFLICT, "This account works for a store or the marketplace. Ask an administrator to remove those roles first."),
    ACCOUNT_HAS_OPEN_ORDERS(HttpStatus.CONFLICT, "You have orders, returns or refunds still under way. You can close your account once they are finished."),
    PASSWORD_UNCHANGED(HttpStatus.UNPROCESSABLE_CONTENT, "The new password must be different from the current one."),
    ROLE_NOT_ASSIGNABLE(HttpStatus.UNPROCESSABLE_CONTENT, "This role cannot be assigned here."),
    SELF_MODIFICATION_FORBIDDEN(HttpStatus.UNPROCESSABLE_CONTENT, "You cannot change your own status or roles."),
    EMAIL_ALREADY_VERIFIED(HttpStatus.CONFLICT, "Your email address is already verified."),
    CODE_RECENTLY_SENT(HttpStatus.TOO_MANY_REQUESTS, "A code was sent less than a minute ago. Please check your email or wait a moment."),
    CODE_SEND_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "Too many codes were requested. Please try again in an hour."),
    CODE_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "The code is wrong or has expired."),
    CODE_ATTEMPTS_EXCEEDED(HttpStatus.UNPROCESSABLE_CONTENT, "Too many wrong codes. Please request a new code."),
    TWO_STEP_ALREADY_ON(HttpStatus.CONFLICT, "Two-step sign-in is already on."),
    TWO_STEP_NOT_ON(HttpStatus.CONFLICT, "Two-step sign-in is not on."),
    TWO_STEP_NOT_SET_UP(HttpStatus.CONFLICT, "Start setting up two-step sign-in first."),
    TWO_STEP_CODE_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "That code is not right. Enter the current code from your authenticator app or email, or a recovery code."),
    TWO_STEP_EMAIL_UNAVAILABLE(HttpStatus.CONFLICT, "Email codes are not available for this account. Use an authenticator app."),
    TWO_STEP_SIGN_IN_EXPIRED(HttpStatus.UNAUTHORIZED, "This sign-in has expired. Enter your email and password again.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    AuthErrorCode(HttpStatus httpStatus, String defaultMessage) {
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
