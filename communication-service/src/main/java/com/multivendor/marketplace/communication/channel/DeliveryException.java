package com.multivendor.marketplace.communication.channel;

/** A channel could not deliver; worth trying again later. The message is safe to log (no content, no secrets). */
public class DeliveryException extends RuntimeException {

    public DeliveryException(String message, Throwable cause) {
        super(message, cause);
    }

    public DeliveryException(String message) {
        super(message);
    }
}
