package com.multivendor.marketplace.payment.provider;

/**
 * The provider could not be asked (connection failure, timeout, 5xx, unreadable answer, or circuit open).
 * Nothing about the payment can be concluded from it: callers keep the current state and ask again later.
 */
public class ProviderUnavailableException extends RuntimeException {

    public ProviderUnavailableException(String message) {
        super(message);
    }

    public ProviderUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
