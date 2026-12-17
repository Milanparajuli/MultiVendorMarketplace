package com.multivendor.marketplace.communication;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Every business error this service can return. Rules (checked by ErrorCodeConventionTest): UPPER_SNAKE_CASE
 * names, a 4xx status (never 5xx), and a plain sentence ending in a period that tells the user what is wrong.
 * Example: ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found."),
 */
public enum CommunicationErrorCode implements ErrorCode {
    CODE_RECENTLY_SENT(HttpStatus.TOO_MANY_REQUESTS, "A code was sent less than a minute ago. Please check your email or wait a moment."),
    CODE_SEND_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "Too many codes were requested. Please try again in an hour."),
    CODE_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "The code is wrong or has expired."),
    CODE_ATTEMPTS_EXCEEDED(HttpStatus.UNPROCESSABLE_CONTENT, "Too many wrong codes. Please request a new code."),
    MAIL_SERVER_NOT_ALLOWED(HttpStatus.UNPROCESSABLE_CONTENT, "Use a public mail server on port 25, 465, 587 or 2525."),
    MAIL_PASSWORD_REQUIRED(HttpStatus.UNPROCESSABLE_CONTENT, "Enter the password for this mail server and username."),
    MAIL_NOT_CONFIGURED(HttpStatus.UNPROCESSABLE_CONTENT, "Email is not set up for this marketplace yet. An administrator has to add the mail server."),
    EMAIL_TEMPLATE_NOT_FOUND(HttpStatus.NOT_FOUND, "Email template not found."),
    NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "Notification not found."),
    CAMPAIGN_NOT_FOUND(HttpStatus.NOT_FOUND, "Campaign not found."),
    CAMPAIGN_DATES_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "A campaign must end after it starts, and run at most 90 days.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    CommunicationErrorCode(HttpStatus httpStatus, String defaultMessage) {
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
