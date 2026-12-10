package com.multivendor.marketplace.shared.kernel.error;

import java.io.IOException;

/** Thrown while reading a request body that exceeds the configured size limit. */
public class PayloadTooLargeException extends IOException {

    public PayloadTooLargeException(long limitBytes) {
        super("Request body exceeds " + limitBytes + " bytes");
    }
}
